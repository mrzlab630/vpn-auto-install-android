package com.vpnautoinstall.app.ui.vultr

import android.app.Application
import android.os.Build
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.provisioning.ProvisionJobEntity
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.app.provisioning.ProvisioningService
import com.vpnautoinstall.app.ui.diagnostics.CloudRef
import com.vpnautoinstall.app.ui.diagnostics.hasSsh
import com.vpnautoinstall.app.ui.ssh.SshCheck
import com.vpnautoinstall.app.ui.util.HostFilter
import com.vpnautoinstall.core.cloud.AccountInfo
import com.vpnautoinstall.core.cloud.CloudError
import com.vpnautoinstall.core.cloud.VultrClient
import com.vpnautoinstall.core.deploy.DeployPlanner
import com.vpnautoinstall.core.deploy.ProfileRecovery
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.model.CloudMeta
import com.vpnautoinstall.core.model.DetectionReport
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import com.vpnautoinstall.core.model.VultrAccount
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.model.VultrOs
import com.vpnautoinstall.core.model.VultrPlan
import com.vpnautoinstall.core.model.VultrRegion
import com.vpnautoinstall.core.probe.flag
import com.vpnautoinstall.core.profile.DesktopInterop
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.ssh.InstallError
import com.vpnautoinstall.core.ssh.SshExecutor
import com.vpnautoinstall.core.ssh.SshSessionFactory
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

internal const val STALE_DESTROY_MESSAGE = "Состояние сервера изменилось. Удаление отменено."

internal data class InstanceKey(val accountId: String, val instanceId: String)

internal fun shouldRequestInstances(force: Boolean, cached: Boolean, failed: Boolean) =
    force || (!cached && !failed)

internal fun MutableMap<InstanceKey, String>.pruneFlags(accountId: String, rows: List<VultrInstance>) {
    val live = rows.mapTo(mutableSetOf()) { it.id }
    keys.filter { it.accountId == accountId && it.instanceId !in live }.forEach { remove(it) }
}

internal fun List<ProvisionJobEntity>.pendingFor(accountId: String, serverId: String) = firstOrNull {
    it.accountId == accountId && it.instanceId == serverId &&
        it.state != ProvisionJobState.CANCELLED && it.state != ProvisionJobState.DONE
}

internal enum class VultrRoute(val title: String) {
    HUB("Vultr"), INSPECTOR("Сервер VPS"), WIZARD("Создать VPS"), PROGRESS("Установка VPN")
}

internal enum class InstanceFilter(val title: String) {
    ALL("Все"), SAVED("В библиотеке"), CLOUD("Только Vultr"), PENDING("Создаётся")
}

internal enum class InstanceSort(val title: String) {
    NAME("А–Я"), NAME_DESC("Я–А"), COST("По цене"), REGION("По региону")
}

internal data class VpnDraft(
    val kind: VpnProtocol = VpnProtocol.HYSTERIA2,
    val domain: String = "www.example.com",
    val acme: Boolean = false,
    val email: String = "",
) {
    fun settings() = VpnSettings(
        protocol = kind.id,
        domain = domain.trim().lowercase(),
        realityDest = domain.trim().lowercase(),
        tlsMode = if (acme) TlsMode.ACME else TlsMode.SELF_SIGNED,
        acmeEmail = if (acme) email.trim() else "",
    )

    fun problem(): String? = try {
        if (kind == VpnProtocol.VLESS_REALITY && Build.VERSION.SDK_INT < 29) {
            "Для REALITY нужен Android 10 или новее."
        } else {
            SettingsValidator.validate(settings())
            null
        }
    } catch (error: IllegalArgumentException) {
        error.message ?: "Проверьте параметры VPN."
    }
}

internal data class WizardDraft(
    val step: Int = 1,
    val hostname: String = "vpn-${UUID.randomUUID().toString().take(6)}",
    val region: String = "",
    val plan: String = "",
    val osId: Int = 0,
    val ipv6: Boolean = true,
    val sshKey: Boolean = true,
    val vpn: VpnDraft = VpnDraft(),
) {
    fun validHost() = hostname.matches(Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"))
}

internal data class LinkedServerSummary(
    val id: String,
    val name: String,
    val host: String,
    val cloud: CloudMeta?,
    val protocol: String,
    val profiles: List<String>,
    val hasSsh: Boolean,
)

internal class VultrViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VpnAutoInstallApp
    private val container = app.container
    val jobs = container.jobs.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val active = container.provisioning.active
    val logs = container.provisioning.logs

    var route by mutableStateOf(VultrRoute.HUB)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var accountsLoaded by mutableStateOf(false)
        private set
    var accounts by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var accountId by mutableStateOf("")
        private set
    private val cachedInfo = mutableStateMapOf<String, AccountInfo>()
    private val cachedInstances = mutableStateMapOf<String, List<VultrInstance>>()
    private val balanceJobs = mutableStateMapOf<String, Job>()
    private val instanceJobs = mutableStateMapOf<String, Job>()
    private val balanceErrors = mutableStateMapOf<String, String>()
    private val instanceErrors = mutableStateMapOf<String, String>()
    val cloudSnapshot get() = cachedInstances.toMap()
    val info get() = cachedInfo[accountId]
    val instances get() = cachedInstances[accountId].orEmpty()
    val refreshingBalance get() = accountId in balanceJobs
    val refreshingInstances get() = accountId in instanceJobs
    val balanceError get() = balanceErrors[accountId]
    val instancesError get() = instanceErrors[accountId]
    private var summaries by mutableStateOf<List<LinkedServerSummary>>(emptyList())
    private val savedInstanceIds by derivedStateOf {
        instances.mapNotNullTo(mutableSetOf()) { server ->
            val target = CloudRef(accountId, server)
            server.id.takeIf { summaries.any { target.matches(it.cloud, it.host) } }
        }
    }
    var search by mutableStateOf("")
    var filter by mutableStateOf(InstanceFilter.ALL)
    var sort by mutableStateOf(InstanceSort.NAME)
    var selected by mutableStateOf<VultrInstance?>(null)
        private set
    var detection by mutableStateOf<DetectionReport?>(null)
        private set
    private val checkedFlags = mutableStateMapOf<InstanceKey, String>()
    fun checkedFlag(server: VultrInstance) = checkedFlags[InstanceKey(accountId, server.id)]

    private fun inspecting(target: InstanceKey) =
        route == VultrRoute.INSPECTOR && accountId == target.accountId &&
            selected?.id == target.instanceId && !container.lock.isLocked.value

    var diagnostics by mutableStateOf<Diagnostics?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var hostChallenge by mutableStateOf<SshCheck.Challenge?>(null)
    var wizard by mutableStateOf(WizardDraft())
    var regions by mutableStateOf<List<VultrRegion>>(emptyList())
        private set
    var plans by mutableStateOf<List<VultrPlan>>(emptyList())
        private set
    var available by mutableStateOf<List<VultrPlan>>(emptyList())
        private set
    var images by mutableStateOf<List<VultrOs>>(emptyList())
        private set
    var currentJobId by mutableStateOf("")
        private set

    private var operation: Job? = null
    private var navigation: Job? = null

    init {
        viewModelScope.launch {
            container.lock.isLocked.collect { locked ->
                if (locked) clearSession()
            }
        }
        // A purchase may finish while another tab is visible. Viewing an old job, on
        // the other hand, must not trigger a cloud refresh when leaving progress.
        viewModelScope.launch {
            var running = active.value
            active.collect { current ->
                val finished = running - current
                running = current
                if (finished.isNotEmpty() && !container.lock.isLocked.value) {
                    if (accountsLoaded) refreshLibrary()
                    for (id in finished) {
                        val job = runCatchingNonCancellation { container.jobs.get(id) }.getOrNull() ?: continue
                        val instanceId = job.instanceId ?: continue
                        if (job.osId != 0 && cachedInstances[job.accountId]?.none { it.id == instanceId } == true) {
                            requestInstances(job.accountId, force = true)
                        }
                    }
                }
            }
        }
    }

    private fun clearSession() {
        container.identityGate.cancelPending()
        checkedFlags.clear()
        navigation?.cancel()
        navigation = null
        operation?.cancel()
        operation = null
        busy = false
        checking = false
        error = null
        route = VultrRoute.HUB
        accountsLoaded = false
        accounts = emptyMap()
        accountId = ""
        balanceJobs.values.forEach { it.cancel() }
        instanceJobs.values.forEach { it.cancel() }
        balanceJobs.clear()
        instanceJobs.clear()
        balanceErrors.clear()
        instanceErrors.clear()
        cachedInfo.clear()
        cachedInstances.clear()
        summaries = emptyList()
        search = ""
        selected = null
        detection = null
        diagnostics = null
        hostChallenge = null
        wizard = WizardDraft()
        regions = emptyList()
        plans = emptyList()
        available = emptyList()
        images = emptyList()
        currentJobId = ""
    }

    override fun onCleared() {
        clearSession()
        super.onCleared()
    }

    private fun perform(action: suspend () -> Unit) {
        if (busy || container.lock.isLocked.value) return
        busy = true
        error = null
        operation = viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                error = when (failure) {
                    is CloudError -> failure.message
                    is HostKeyVerificationException -> if (failure.expectedFingerprint != null) {
                        "Ключ SSH изменился. Соединение отклонено."
                    } else "Подтвердите ключ сервера в настройках SSH и повторите попытку."
                    is InstallError -> failure.message.take(320).ifBlank { "Проверьте доступ SSH и сохранённые учётные данные." }
                    else -> "Не удалось выполнить операцию. Проверьте доступ к хранилищу и сети."
                }
            } finally {
                if (isActive) busy = false
            }
        }
    }

    private suspend fun client(id: String = accountId) = container.withVault { repository ->
        val snapshot = repository.load()
        val account = snapshot.vultrAccounts.single { it.id == id }
        VultrClient(account.apiKey, snapshot.proxy)
    }

    suspend fun saveAccount(existingId: String?, name: String, key: SecretString): String {
        val (id, names) = container.withVault { repository ->
            val data = repository.load()
            val account = VultrAccount(existingId ?: UUID.randomUUID().toString(), name, key)
            val updated = if (existingId == null) data.vultrAccounts + account else {
                check(data.vultrAccounts.any { it.id == existingId })
                data.vultrAccounts.map { if (it.id == existingId) account else it }
            }
            repository.save(data.copy(vultrAccounts = updated))
            account.id to updated.associate { it.id to it.name }
        }
        container.lock.requireAccess()
        invalidateAccount(id)
        accounts = names
        accountsLoaded = true
        if (accountId.isEmpty() || accountId == id) {
            accountId = id
            plans = emptyList()
            selected = null
            route = VultrRoute.HUB
        }
        requestInstances(id, force = false)
        return id
    }

    private fun invalidateAccount(id: String) {
        balanceJobs.remove(id)?.cancel()
        instanceJobs.remove(id)?.cancel()
        balanceErrors.remove(id)
        instanceErrors.remove(id)
        cachedInfo.remove(id)
        cachedInstances.remove(id)
        checkedFlags.pruneFlags(id, emptyList())
    }

    fun ensureLoaded() {
        if (route != VultrRoute.HUB || busy || container.lock.isLocked.value) return
        if (!accountsLoaded) {
            perform {
                refreshLibrary()
                if (route == VultrRoute.HUB) loadMissing()
            }
        } else loadMissing()
    }

    private fun loadMissing() {
        if (accountId !in accounts) return
        if (info == null && balanceError == null) refreshBalance()
        requestInstances(accountId, force = false)
    }

    fun selectAccount(id: String) {
        if (busy || id !in accounts || container.lock.isLocked.value) return
        switchAccount(id)
        loadMissing()
    }

    private fun switchAccount(id: String) {
        if (accountId != id) {
            accountId = id
            plans = emptyList()
            available = emptyList()
        }
        error = null
    }

    fun refreshBalance() {
        val id = accountId
        if (id.isEmpty() || refreshingBalance || container.lock.isLocked.value) return
        balanceErrors.remove(id)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val api = client(id)
                val value = runInterruptible(Dispatchers.IO) { api.account() }
                if (!container.lock.isLocked.value) cachedInfo[id] = value
            } catch (failure: Exception) {
                ensureActive()
                balanceErrors[id] = (failure as? CloudError)?.message ?: "Не удалось обновить баланс."
            } finally {
                if (isActive) balanceJobs.remove(id)
            }
        }
        balanceJobs[id] = job
        job.start()
    }

    fun refreshInstances() {
        requestInstances(accountId, force = true)
    }

    // Servers and Vultr join the same request, even if the user switches tabs mid-download.
    fun requestInstances(id: String, force: Boolean): Job? {
        if (id.isEmpty() || container.lock.isLocked.value) return null
        instanceJobs[id]?.let { return it }
        if (!shouldRequestInstances(force, id in cachedInstances, id in instanceErrors)) return null
        instanceErrors.remove(id)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val api = client(id)
                val rows = runInterruptible(Dispatchers.IO) {
                    api.listInstances().map { it.copy(defaultPassword = null) }
                }
                if (!container.lock.isLocked.value) {
                    cachedInstances[id] = rows
                    checkedFlags.pruneFlags(id, rows)
                    if (force && id == accountId) refreshLibrary()
                }
            } catch (failure: Exception) {
                ensureActive()
                instanceErrors[id] = (failure as? CloudError)?.message ?: "Не удалось обновить список VPS."
            } finally {
                if (isActive) instanceJobs.remove(id)
            }
        }
        instanceJobs[id] = job
        job.start()
        return job
    }

    fun openInstance(id: String, instanceId: String) {
        if (container.lock.isLocked.value) return
        navigation?.cancel()
        navigation = viewModelScope.launch {
            operation?.join()
            val cached = cachedInstances[id]?.singleOrNull { it.id == instanceId }
            if (cached != null) {
                switchAccount(id)
                inspect(cached)
            } else perform {
                route = VultrRoute.HUB
                if (!accountsLoaded) refreshLibrary()
                if (id !in accounts) throw CloudError("Аккаунт Vultr не найден.")
                switchAccount(id)
                requestInstances(id, force = true)?.join()
                if (instancesError == null) {
                    inspect(instances.singleOrNull { it.id == instanceId }
                        ?: throw CloudError("Сервер не найден в аккаунте Vultr."))
                }
            }
        }
    }

    fun linked(server: VultrInstance): List<LinkedServerSummary> {
        val target = CloudRef(accountId, server)
        return summaries.filter { target.matches(it.cloud, it.host) }.sortedByDescending { it.cloud != null }
    }

    suspend fun refreshLibrary() {
        runCatchingNonCancellation {
            container.withVault { repository ->
                val data = repository.load()
                data.vultrAccounts.associate { it.id to it.name } to data.servers.map { record ->
                    LinkedServerSummary(
                        record.id, record.name, record.host, record.cloud, record.protocolLabel,
                        record.result?.profiles.orEmpty().map { it.name }, record.hasSsh,
                    )
                }
            }
        }.onSuccess { (names, rows) ->
            if (!container.lock.isLocked.value) {
                for (id in accounts.keys - names.keys) invalidateAccount(id)
                accounts = names
                accountsLoaded = true
                if (accountId !in names) switchAccount(names.keys.firstOrNull().orEmpty())
                summaries = rows
            }
        }.onFailure {
            if (!container.lock.isLocked.value) error = "Не удалось обновить библиотеку серверов."
        }
    }

    suspend fun profileUri(recordId: String, index: Int): String = container.withVault { repository ->
        val server = repository.load().servers.single { it.id == recordId }
        DesktopInterop.clientUri(checkNotNull(server.result).profiles[index])
    }

    fun price(server: VultrInstance) =
        server.monthlyCost ?: plans.firstOrNull { it.id == server.plan }?.monthlyCost

    fun category(server: VultrInstance) = when {
        server.status in setOf("pending", "installing") || server.serverStatus == "installing" -> InstanceFilter.PENDING
        server.id in savedInstanceIds -> InstanceFilter.SAVED
        else -> InstanceFilter.CLOUD
    }

    fun filtered() = instances.filter { server ->
        (filter == InstanceFilter.ALL || category(server) == filter) &&
            HostFilter.matches(
                search, server.displayName, server.label, server.region, server.mainIp, server.ipv6, server.id, server.plan,
            )
    }.let { matching ->
        when (sort) {
            InstanceSort.NAME -> HostFilter.byName(matching) { it.displayName }
            InstanceSort.NAME_DESC -> HostFilter.byName(matching, ascending = false) { it.displayName }
            InstanceSort.COST -> matching.sortedBy { price(it) ?: Double.MAX_VALUE }
            InstanceSort.REGION -> matching.sortedBy { it.region }
        }
    }

    fun back() {
        if (route == VultrRoute.WIZARD && wizard.step > 1) {
            wizard = wizard.copy(step = wizard.step - 1)
        } else {
            route = VultrRoute.HUB
            selected = null
            detection = null
            diagnostics = null
            hostChallenge = null
            if (accountsLoaded) loadMissing() else ensureLoaded()
        }
        error = null
    }

    fun inspect(server: VultrInstance) {
        selected = server
        detection = null
        hostChallenge = null
        diagnostics = null
        route = VultrRoute.INSPECTOR
        error = null
    }

    fun checkBlocking() = perform {
        val server = checkNotNull(selected)
        val target = InstanceKey(accountId, server.id)
        checking = true
        diagnostics = null
        try {
            val result = container.diagnostics.checkInstance(accountId, server)
            if (inspecting(target)) {
                diagnostics = result
                // A concurrent inventory refresh may already have removed this instance.
                if (instances.any { it.id == server.id }) {
                    result.region?.flag?.takeIf { it.isNotBlank() }?.let { checkedFlags[target] = it }
                }
            }
        } finally {
            if (currentCoroutineContext().isActive) checking = false
        }
    }

    fun detect(approved: SshCheck.Challenge? = null) = perform {
        val server = checkNotNull(selected)
        val key = InstanceKey(accountId, server.id)
        hostChallenge = null
        detection = null
        val target = CloudRef(accountId, server)
        val (known, factory, proxy) = container.withVault { repository ->
            val data = repository.load()
            val record = data.servers.sshRecord(target)
            Triple(record, SshSessionFactory(repository) { host, port, algorithm, fingerprint ->
                container.lock.requireAccess()
                approved == SshCheck.Challenge(host, port, algorithm, fingerprint)
            }, data.proxy)
        }
        val endpoint = known ?: run {
            val api = client(key.accountId)
            val current = runInterruptible(Dispatchers.IO) { api.getInstance(server.id) }
            val password = current.defaultPassword?.takeUnless { it.isEmpty() }
                ?: throw InstallError("ssh", "Нет данных для входа. Настройте и проверьте доступ SSH.")
            if (server.mainIp != current.mainIp) throw CloudError("Адрес VPS изменился. Обновите список Vultr.")
            ServerRecord(name = current.displayName, host = current.mainIp, sshPassword = password)
        }
        try {
            val report = runInterruptible(Dispatchers.IO) {
                val plan = DeployPlanner(container.scriptAssembler).planDetect()
                SshExecutor.executePlan(factory, endpoint.copy(proxy = endpoint.proxy ?: proxy), plan) as DetectionReport
            }
            if (inspecting(key)) detection = report
        } catch (error: HostKeyVerificationException) {
            if (error.expectedFingerprint != null || approved != null) {
                throw InstallError("ssh", "Ключ SSH изменился. Соединение отклонено.")
            }
            if (inspecting(key)) {
                hostChallenge = SshCheck.Challenge(error.host, error.port, error.algorithm, error.actualFingerprint)
            }
        }
    }

    private fun List<ServerRecord>.sshRecord(target: CloudRef): ServerRecord? =
        filter { it.hasSsh && target.matches(it.cloud, it.host) }.maxByOrNull { if (it.cloud != null) 1 else 0 }

    fun sshSaved(key: InstanceKey, onSaved: (InstanceKey, String) -> Unit) {
        if (!inspecting(key)) return
        error = null
        diagnostics = null
        hostChallenge = null
        onSaved(key, "Доступ SSH сохранён")
    }

    fun recoverProfiles(onVaultChanged: () -> Unit, onSaved: (InstanceKey, String) -> Unit) = perform {
        val server = checkNotNull(selected)
        val key = InstanceKey(accountId, server.id)
        val target = CloudRef(accountId, server)
        val (source, factory, proxy) = container.withVault { repository ->
            val data = repository.load()
            val record = data.servers.sshRecord(target)
                ?: throw InstallError("ssh", "Сначала настройте и проверьте доступ SSH.")
            Triple(record, SshSessionFactory(repository), data.proxy)
        }
        val recovered = runInterruptible(Dispatchers.IO) {
            ProfileRecovery.recover(factory, source.copy(proxy = source.proxy ?: proxy))
        }
        container.withVault { repository ->
            val data = repository.load()
            check(data.servers.singleOrNull { it.id == source.id } == source)
            val records = data.servers.toMutableList()
            for (item in recovered) {
                val match = records.indexOfFirst {
                    target.matches(it.cloud, it.host) && it.protocolLabel == item.protocol.id
                }
                // Promote a fresh SSH-only entry instead of leaving a duplicate alongside its profiles.
                val index = if (match >= 0) match else records.indexOfFirst { it.id == source.id && it.sshOnly }
                val record = records.getOrNull(index) ?: source.copy(
                    id = UUID.randomUUID().toString(), name = server.displayName, createdAt = System.currentTimeMillis(),
                )
                val metadata = target.cloud.copy(provisioning = record.cloud?.provisioning == true && index >= 0)
                val updated = record.copy(cloud = metadata, settings = item.settings, result = item.result)
                if (index >= 0) records[index] = updated else records.add(updated)
            }
            repository.save(data.copy(servers = records))
        }
        if (inspecting(key)) {
            onSaved(key, "Сохранено профилей: ${recovered.sumOf { it.profiles.size }}")
        }
        onVaultChanged()
        refreshLibrary()
    }

    fun destroy(confirmation: String) = perform {
        val server = checkNotNull(selected)
        check(server.hostname.isNotBlank() && confirmation == server.hostname)
        val targetAccount = accountId
        val api = client(targetAccount)
        val hostname = runInterruptible(Dispatchers.IO) { api.getInstance(server.id).hostname }
        if (hostname != confirmation) throw CloudError("Имя сервера изменилось. Обновите список Vultr.")
        container.lock.requireAccess()
        if (targetAccount != accountId || route != VultrRoute.INSPECTOR ||
            jobs.value.pendingFor(targetAccount, server.id) != null ||
            !VpsDestroyGuard.canExecute(confirmation, server.hostname, server.id, selected?.id, !container.lock.isLocked.value)
        ) throw CloudError(STALE_DESTROY_MESSAGE)
        runInterruptible(Dispatchers.IO) {
            container.lock.requireAccess()
            api.deleteInstance(server.id)
        }
        checkedFlags.remove(InstanceKey(targetAccount, server.id))
        instanceJobs.remove(targetAccount)?.cancel()
        cachedInstances[targetAccount]?.let { rows ->
            cachedInstances[targetAccount] = rows.filterNot { it.id == server.id }
        }
        if (targetAccount == accountId && selected?.id == server.id) back()
    }

    fun openWizard() {
        if (busy) return
        error = null
        wizard = WizardDraft()
        available = emptyList()
        route = VultrRoute.WIZARD
    }

    fun loadCatalog() = perform {
        val api = client()
        regions = runInterruptible(Dispatchers.IO) { api.regions() }
        if (plans.isEmpty()) plans = runInterruptible(Dispatchers.IO) { api.plans() }
        images = runInterruptible(Dispatchers.IO) { api.images() }
        val firstRegion = regions.firstOrNull() ?: throw CloudError("Нет доступных регионов Vultr.")
        val firstImage = images.firstOrNull() ?: throw CloudError("Нет подходящих образов Linux x64.")
        wizard = wizard.copy(step = 2, osId = wizard.osId.takeIf { it != 0 } ?: firstImage.id)
        loadAvailability(api, wizard.region.ifEmpty { firstRegion.id })
    }

    fun chooseRegion(region: String) = perform { loadAvailability(client(), region) }

    private suspend fun loadAvailability(api: VultrClient, region: String) {
        available = emptyList()
        val oldPlan = wizard.plan
        wizard = wizard.copy(region = region, plan = "")
        val ids = runInterruptible(Dispatchers.IO) { api.availablePlans(region) }
        available = plans.filter { it.id in ids }
        wizard = wizard.copy(plan = available.firstOrNull { it.id == oldPlan }?.id ?: available.firstOrNull()?.id.orEmpty())
        if (available.isEmpty()) throw CloudError("Нет доступных тарифов. Выберите другой регион.")
    }

    fun purchase() {
        if (route != VultrRoute.WIZARD || wizard.step != 3 || !wizard.validHost() ||
            available.none { it.id == wizard.plan } || images.none { it.id == wizard.osId }
        ) return
        submit(wizard.vpn, null)
    }

    fun install(vpn: VpnDraft) = submit(vpn, checkNotNull(selected))

    private fun submit(vpn: VpnDraft, existing: VultrInstance?) = perform {
        check(vpn.problem() == null)
        val settings = vpn.settings()
        val job = ProvisionJobEntity(
            accountId = accountId,
            hostname = existing?.displayName ?: wizard.hostname,
            region = existing?.region ?: wizard.region,
            plan = existing?.plan ?: wizard.plan,
            osId = if (existing == null) wizard.osId else 0,
            enableIpv6 = existing?.let { it.ipv6.isNotBlank() && it.ipv6 != "::" } ?: wizard.ipv6,
            useSshKey = existing == null && wizard.sshKey,
            protocol = settings.protocol,
            domain = settings.domain,
            usesAcme = vpn.acme,
            acmeEmail = settings.acmeEmail,
            instanceId = existing?.id,
            state = if (existing == null) ProvisionJobState.CREATED else ProvisionJobState.INSTANCE_PERSISTED,
        )
        container.jobs.insert(job)
        progress(job.jobId)
        ProvisioningService.start(app, job.jobId)
    }

    fun progress(id: String) {
        error = null
        currentJobId = id
        route = VultrRoute.PROGRESS
    }

    fun resume(autoDns: Boolean? = null, fingerprint: String? = null) = perform {
        ProvisioningService.start(app, currentJobId, autoDns, fingerprint)
    }

    fun cancel() = perform { container.provisioning.cancel(currentJobId) }
}
