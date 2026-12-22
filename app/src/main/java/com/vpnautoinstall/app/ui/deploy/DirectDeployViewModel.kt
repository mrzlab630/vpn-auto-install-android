package com.vpnautoinstall.app.ui.deploy

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.provisioning.withClientProfiles
import com.vpnautoinstall.core.deploy.DeployPlanner
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.deploy.XrayBundle
import com.vpnautoinstall.core.model.*
import com.vpnautoinstall.core.profile.ProfileGenerator
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.ssh.InstallError
import com.vpnautoinstall.core.ssh.SshExecutor
import com.vpnautoinstall.core.ssh.SshSessionFactory
import com.vpnautoinstall.core.vault.VaultSshKey
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class SshDraft(
    val host: String = "",
    val port: Int = 22,
    val user: String = "root",
    val keyId: String? = null,
    val password: SecretString = SecretString(""),
    val proxy: ProxyConfig? = null,
) {
    fun endpoint(keys: List<VaultSshKey>): ServerRecord {
        val key = keyId?.let { id ->
            requireNotNull(keys.find { it.id == id }) { "Выберите ключ SSH." }
        }
        require(key != null || !password.isEmpty()) { "Введите пароль SSH." }
        if (proxy != null) SettingsValidator.host(proxy.host)
        val address = host.trim().removeSurrounding("[", "]")
        return ServerRecord(
            name = address, host = address, sshPort = port, sshUser = user.trim(),
            sshPassword = password.takeUnless { it.isEmpty() },
            sshPrivateKey = key?.privateKey, sshPassphrase = key?.passphrase, proxy = proxy,
        ).also(SettingsValidator::endpoint)
    }
}

internal enum class DirectStep(val title: String) {
    SSH("Подключение SSH"), SETTINGS("Настройки VPN"), PROGRESS("Установка VPN")
}

internal class DirectDeployViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as VpnAutoInstallApp).container
    private var checkJob: Job? = null
    private val output = MutableStateFlow<List<String>>(emptyList())
    val logs = output.asStateFlow()

    var ssh by mutableStateOf(SshDraft())
        private set
    var vpn by mutableStateOf(VpnSettings(VpnProtocol.HYSTERIA2.id))
    var keys by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var step by mutableStateOf(DirectStep.SSH)
        private set
    var challenge by mutableStateOf<HostKeyVerificationException?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var savedId by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            container.lock.isLocked.collect { locked ->
                if (locked) {
                    keys = emptyMap()
                    if (step != DirectStep.PROGRESS || !busy) reset()
                }
            }
        }
    }

    suspend fun loadKeys() {
        try {
            keys = container.withVault { it.load().availableSshKeys().associate { key -> key.id to key.name } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "Не удалось открыть ключи SSH."
        }
    }

    fun edit(value: SshDraft) {
        if (!busy && step == DirectStep.SSH) {
            ssh = value
            challenge = null
            error = null
        }
    }

    fun reset() {
        if (step == DirectStep.PROGRESS && busy) return
        checkJob?.cancel()
        busy = false
        step = DirectStep.SSH
        edit(SshDraft())
        vpn = VpnSettings(VpnProtocol.HYSTERIA2.id)
        output.value = emptyList()
        savedId = null
    }

    fun back(exit: () -> Unit) {
        if (step == DirectStep.SETTINGS) {
            error = null
            step = DirectStep.SSH
        } else {
            reset()
            exit()
        }
    }

    fun checkSsh(approve: Boolean = false) {
        if (busy || step != DirectStep.SSH) return
        val draft = ssh
        val approved = if (approve) challenge?.actualFingerprint else null
        challenge = null
        error = null
        busy = true
        checkJob = viewModelScope.launch {
            try {
                val (endpoint, factory) = container.withVault { repository ->
                    draft.endpoint(repository.load().availableSshKeys()) to
                        SshSessionFactory(repository) { _, _, _, key -> key == approved }
                }
                runInterruptible(Dispatchers.IO) { factory.checkConnection(endpoint) }
                step = DirectStep.SETTINGS
            } catch (e: CancellationException) {
                throw e
            } catch (e: HostKeyVerificationException) {
                if (e.expectedFingerprint == null && approved == null) challenge = e
                else error = "Ключ сервера изменился. Соединение отклонено."
            } catch (e: Exception) {
                error = when (e) {
                    is IllegalArgumentException, is InstallError -> e.message
                    else -> "Не удалось проверить подключение SSH."
                }
            } finally {
                if (isActive) busy = false
            }
        }
    }

    fun install() {
        if (busy || step != DirectStep.SETTINGS) return
        val draft = ssh
        val settings = vpn
        try {
            SettingsValidator.validate(settings)
        } catch (e: IllegalArgumentException) {
            error = e.message
            return
        }
        busy = true
        error = null
        ssh = SshDraft()
        step = DirectStep.PROGRESS
        output.value = listOf("Подготовка конфигурации…")
        viewModelScope.launch {
            try {
                container.lock.acquireServiceLease().use { lease ->
                    val (endpoint, factory, plan) = container.withVault(lease) { repository ->
                        // Keep only the selected ID between steps, not the vault's private key.
                        val endpoint = draft.endpoint(repository.load().availableSshKeys()).copy(settings = settings)
                        val plan = DeployPlanner(container.scriptAssembler).planInstall(endpoint)
                        // A long, escaped XHTTP path must fail before changing the server.
                        val bundle = plan.bundle
                        if (bundle is XrayBundle && settings.realityTransport == RealityTransport.XHTTP) {
                            ProfileGenerator.buildProfiles(
                                endpoint.host, settings, bundle, RemoteResult(bundle.protocol.id),
                            )
                        }
                        Triple(endpoint, SshSessionFactory(repository), plan)
                    }
                    val result = runInterruptible(Dispatchers.IO) {
                        val remote = SshExecutor.executePlan(factory, endpoint, plan) { line ->
                            output.update { (it + line.take(320)).takeLast(80) }
                        } as RemoteResult
                        remote.withClientProfiles(endpoint, checkNotNull(plan.bundle))
                    }
                    withContext(NonCancellable) {
                        container.withVault(lease) { repository ->
                            val snapshot = repository.load()
                            repository.save(snapshot.copy(servers = snapshot.servers + endpoint.copy(result = result)))
                        }
                    }
                    savedId = endpoint.id
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when (e) {
                    is HostKeyVerificationException -> "Ключ SSH не совпадает. Установка остановлена."
                    is InstallError -> e.message.take(320)
                    is IllegalArgumentException -> "Не удалось подготовить профиль. Проверьте параметры и длину пути."
                    else -> "Не удалось завершить установку. Проверьте сервер и хранилище."
                }
            } finally {
                busy = false
            }
        }
    }
}
