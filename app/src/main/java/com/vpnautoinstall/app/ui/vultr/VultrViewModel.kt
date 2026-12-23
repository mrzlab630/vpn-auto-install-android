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
import com.vpnautoinstall.app.ui.util.HostFilter
import com.vpnautoinstall.core.cloud.AccountInfo
import com.vpnautoinstall.core.cloud.CloudError
import com.vpnautoinstall.core.cloud.VultrClient
import com.vpnautoinstall.core.deploy.DeployPlanner
import com.vpnautoinstall.core.deploy.SettingsValidator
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
    var hostChallenge by mutableStateOf<String?>(null)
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

    init {
        viewModelScope.launch {
            container.lock.isLocked.collect { locked ->
                if (locked) clearSession()
            }
        }
    }

    private fun clearSession() {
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
                    is HostKeyVerificationException -> "Ключ SSH изменился. Соединение отклонено."
                    is InstallError -> "Проверьте доступ SSH и сохранённые учётные данные."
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

    fun addAccount(name: String, key: SecretString) = perform {
        val proxy = container.withVault { it.load().proxy }
        val checked = runInterruptible(Dispatchers.IO) { VultrClient(key, proxy).account() }
        val id = UUID.randomUUID().toString()
        container.withVault { repository ->
            val data = repository.load()
            val account = VultrAccount(id, name.trim().ifBlank { checked.name.ifBlank { "Vultr" } }, key)
            repository.save(data.copy(vultrAccounts = data.vultrAccounts + account))
        }
        load(id)
    }

    fun refresh(id: String = accountId) = perform { load(id) }

    private suspend fun load(id: String) {
        val (names, records) = container.withVault { repository ->
            val snapshot = repository.load()
            val names = snapshot.vultrAccounts.associate { it.id to it.name }
            val selectedId = id.takeIf { it in names } ?: names.keys.firstOrNull()
            val records = snapshot.servers.mapNotNull { record ->
                val cloud = record.cloud ?: return@mapNotNull null
                if (cloud.provider != "vultr" || cloud.accountId != selectedId) return@mapNotNull null
                cloud.instanceId to record.protocolLabel
            }.groupBy({ it.first }, { it.second })
            names to records
        }
        accounts = names
        accountsLoaded = true
        library = records
        val newId = id.takeIf { it in names } ?: names.keys.firstOrNull().orEmpty()
        if (accountId != newId) {
            instances = emptyList()
            plans = emptyList()
            info = null
            accountId = newId
        }
        if (accountId.isEmpty()) return
        val api = client()
        info = runInterruptible(Dispatchers.IO) { api.account() }
        instances = runInterruptible(Dispatchers.IO) {
            api.listInstances().map { it.copy(defaultPassword = null) }
        }
        plans = runInterruptible(Dispatchers.IO) { api.plans() }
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

    fun detect(approved: String? = null) = perform {
        val server = checkNotNull(selected)
        hostChallenge = null
        detection = null
        val (known, factory, proxy) = container.withVault { repository ->
            val data = repository.load()
            val record = data.servers.firstOrNull {
                it.cloud?.instanceId == server.id && it.cloud?.accountId == accountId && it.cloud?.provider == "vultr"
            }
            Triple(record, SshSessionFactory(repository) { _, _, _, key -> key == approved }, data.proxy)
        }
        val endpoint = known ?: run {
            val api = client()
            val current = runInterruptible(Dispatchers.IO) { api.getInstance(server.id) }
            ServerRecord(name = current.displayName, host = current.mainIp, sshPassword = current.defaultPassword)
        }
        try {
            val report = runInterruptible(Dispatchers.IO) {
                val plan = DeployPlanner(container.scriptAssembler).planDetect()
                SshExecutor.executePlan(factory, endpoint.copy(proxy = endpoint.proxy ?: proxy), plan) as DetectionReport
            }
            if (selected?.id == server.id) detection = report
        } catch (error: HostKeyVerificationException) {
            if (error.expectedFingerprint != null || approved != null) throw error
            if (selected?.id == server.id) hostChallenge = error.actualFingerprint
        }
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
