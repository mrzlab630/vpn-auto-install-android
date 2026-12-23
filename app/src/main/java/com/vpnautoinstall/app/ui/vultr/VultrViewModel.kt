package com.vpnautoinstall.app.ui.vultr

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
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
import com.vpnautoinstall.core.profile.DesktopInterop
import com.vpnautoinstall.core.util.displayLabel
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.ssh.InstallError
import com.vpnautoinstall.core.ssh.SshExecutor
import com.vpnautoinstall.core.ssh.SshSessionFactory
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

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
    var info by mutableStateOf<AccountInfo?>(null)
        private set
    var instances by mutableStateOf<List<VultrInstance>>(emptyList())
        private set
    var library by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    private var summaries by mutableStateOf<List<LinkedServerSummary>>(emptyList())
    var savedNotice by mutableStateOf<String?>(null)
        private set
    var search by mutableStateOf("")
    var filter by mutableStateOf(InstanceFilter.ALL)
    var sort by mutableStateOf(InstanceSort.NAME)
    var selected by mutableStateOf<VultrInstance?>(null)
        private set
    var detection by mutableStateOf<DetectionReport?>(null)
        private set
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
    }

    private fun clearSession() {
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
        info = null
        instances = emptyList()
        library = emptyMap()
        summaries = emptyList()
        savedNotice = null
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
                    } else "Подтвердите ключ сервера в разделе «Доступ SSH» и повторите попытку."
                    is InstallError -> failure.message.take(320).ifBlank { "Проверьте доступ SSH и сохранённые учётные данные." }
                    else -> "Не удалось выполнить операцию. Проверьте доступ к хранилищу и сети."
                }
            } finally {
                if (isActive) busy = false
            }
        }
    }

    private suspend fun client() = container.withVault { repository ->
        val snapshot = repository.load()
        val account = snapshot.vultrAccounts.single { it.id == accountId }
        VultrClient(account.apiKey, snapshot.proxy)
    }

    suspend fun saveAccount(existingId: String?, name: String, key: SecretString): String =
        container.withVault { repository ->
            val data = repository.load()
            val account = VultrAccount(existingId ?: UUID.randomUUID().toString(), name, key)
            val updated = if (existingId == null) data.vultrAccounts + account else {
                check(data.vultrAccounts.any { it.id == existingId })
                data.vultrAccounts.map { if (it.id == existingId) account else it }
            }
            repository.save(data.copy(vultrAccounts = updated))
            account.id
        }

    fun openAccount(id: String) = perform { load(id) }
    fun refresh(id: String = accountId) = perform { load(id) }

    fun openInstance(id: String, instanceId: String) {
        navigation?.cancel()
        navigation = viewModelScope.launch {
            operation?.join()
            perform {
                route = VultrRoute.HUB
                load(id, instanceId)
            }
        }
    }

    private suspend fun load(id: String, open: String? = null) {
        val names = container.withVault { repository ->
            repository.load().vultrAccounts.associate { it.id to it.name }
        }
        accounts = names
        accountsLoaded = true
        if (open != null && id !in names) throw CloudError("Аккаунт Vultr не найден.")
        val newId = id.takeIf { it in names } ?: names.keys.firstOrNull().orEmpty()
        if (accountId != newId) {
            instances = emptyList()
            plans = emptyList()
            library = emptyMap()
            info = null
            accountId = newId
        }
        if (accountId.isEmpty()) return
        val api = client()
        if (open == null) info = runInterruptible(Dispatchers.IO) { api.account() }
        instances = runInterruptible(Dispatchers.IO) {
            api.listInstances().map { it.copy(defaultPassword = null) }
        }
        if (open != null) {
            inspect(instances.singleOrNull { it.id == open } ?: throw CloudError("Сервер не найден в аккаунте Vultr."))
            // The inspector loads its own local summaries. Do not gate SSH on balance or catalog access.
            return
        }
        refreshLibrary()
        plans = runInterruptible(Dispatchers.IO) { api.plans() }
    }

    fun linked(server: VultrInstance): List<LinkedServerSummary> {
        val target = CloudRef(accountId, server)
        return summaries.filter { target.matches(it.cloud, it.host) }.sortedByDescending { it.cloud != null }
    }

    suspend fun refreshLibrary() {
        runCatchingNonCancellation {
            container.withVault { repository ->
                repository.load().servers.map { record ->
                    LinkedServerSummary(
                        record.id, record.name, record.host, record.cloud, record.protocolLabel,
                        record.result?.profiles.orEmpty().map { it.name }, record.hasSsh,
                    )
                }
            }
        }.onSuccess { rows ->
            if (!container.lock.isLocked.value) {
                summaries = rows
                library = instances.mapNotNull { server ->
                    val records = linked(server)
                    if (records.isEmpty()) null else server.id to records.map { it.protocol }
                }.toMap()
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
        server.id in library -> InstanceFilter.SAVED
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
            val reload = route == VultrRoute.PROGRESS
            route = VultrRoute.HUB
            selected = null
            detection = null
            diagnostics = null
            hostChallenge = null
            if (reload) refresh()
        }
        error = null
    }

    fun inspect(server: VultrInstance) {
        selected = server
        savedNotice = null
        detection = null
        hostChallenge = null
        diagnostics = null
        route = VultrRoute.INSPECTOR
        error = null
    }

    fun checkBlocking() = perform {
        val server = checkNotNull(selected)
        checking = true
        diagnostics = null
        try {
            val result = container.diagnostics.checkInstance(accountId, server)
            if (selected?.id == server.id) diagnostics = result
        } finally {
            if (currentCoroutineContext().isActive) checking = false
        }
    }

    fun detect(approved: SshCheck.Challenge? = null) = perform {
        val server = checkNotNull(selected)
        hostChallenge = null
        detection = null
        val target = CloudRef(accountId, server)
        val (known, factory, proxy) = container.withVault { repository ->
            val data = repository.load()
            val record = data.servers.sshRecord(target)
            Triple(record, SshSessionFactory(repository) { host, port, algorithm, key ->
                container.lock.requireAccess()
                approved == SshCheck.Challenge(host, port, algorithm, key)
            }, data.proxy)
        }
        val endpoint = known ?: run {
            val api = client()
            val current = runInterruptible(Dispatchers.IO) { api.getInstance(server.id) }
            val password = current.defaultPassword?.takeUnless { it.isEmpty() }
                ?: throw InstallError("ssh", "Нет данных для входа. Настройте и проверьте «Доступ SSH».")
            if (server.mainIp != current.mainIp) throw CloudError("Адрес VPS изменился. Обновите список Vultr.")
            ServerRecord(name = current.displayName, host = current.mainIp, sshPassword = password)
        }
        try {
            val report = runInterruptible(Dispatchers.IO) {
                val plan = DeployPlanner(container.scriptAssembler).planDetect()
                SshExecutor.executePlan(factory, endpoint.copy(proxy = endpoint.proxy ?: proxy), plan) as DetectionReport
            }
            if (selected?.id == server.id) detection = report
        } catch (error: HostKeyVerificationException) {
            if (error.expectedFingerprint != null || approved != null) {
                throw InstallError("ssh", "Ключ SSH изменился. Соединение отклонено.")
            }
            if (selected?.id == server.id) {
                hostChallenge = SshCheck.Challenge(error.host, error.port, error.algorithm, error.actualFingerprint)
            }
        }
    }

    private fun List<ServerRecord>.sshRecord(target: CloudRef): ServerRecord? =
        filter { it.hasSsh && target.matches(it.cloud, it.host) }.maxByOrNull { if (it.cloud != null) 1 else 0 }

    fun sshSaved() {
        error = null
        diagnostics = null
        hostChallenge = null
        savedNotice = "Доступ SSH сохранён."
    }

    fun recoverProfiles(onVaultChanged: () -> Unit) = perform {
        val server = checkNotNull(selected)
        val target = CloudRef(accountId, server)
        savedNotice = null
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
        if (selected?.id == server.id) {
            savedNotice = "Сохранено профилей: ${recovered.sumOf { it.profiles.size }} · " +
                recovered.joinToString { it.protocol.displayLabel }
        }
        onVaultChanged()
        refreshLibrary()
    }

    fun destroy(confirmation: String) = perform {
        val server = checkNotNull(selected)
        check(server.hostname.isNotBlank() && confirmation == server.hostname)
        val api = client()
        val hostname = runInterruptible(Dispatchers.IO) { api.getInstance(server.id).hostname }
        if (hostname != confirmation) throw CloudError("Имя сервера изменилось. Обновите список Vultr.")
        container.lock.requireAccess()
        runInterruptible(Dispatchers.IO) { api.deleteInstance(server.id) }
        instances = instances.filterNot { it.id == server.id }
        back()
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
