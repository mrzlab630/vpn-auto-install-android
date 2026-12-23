package com.vpnautoinstall.app.ui.ssh

import com.vpnautoinstall.app.AppContainer
import com.vpnautoinstall.app.ui.diagnostics.CloudRef
import com.vpnautoinstall.app.ui.diagnostics.ServerLibrary
import com.vpnautoinstall.app.ui.diagnostics.hasSsh
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.model.*
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.ssh.InstallError
import com.vpnautoinstall.core.ssh.SshSessionFactory
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import com.vpnautoinstall.core.vault.VaultData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

internal data class ProxyView(
    val type: ProxyType, val host: String, val port: Int, val user: String, val hasPassword: Boolean,
)

internal data class SshUiSummary(
    val recordId: String?,
    val user: String,
    val port: Int,
    val hasPassword: Boolean,
    val keyId: String?,
    val hasKey: Boolean,
    val proxy: ProxyView?,
    val globalProxy: Boolean,
)

internal data class SshKeysState(val keys: Map<String, String> = emptyMap(), val failed: Boolean = false)

internal enum class SshMode(val label: String) {
    EXISTING("Сохранённые"), PASSWORD("Пароль"), KEY("Ключ SSH"),
}

internal data class SshForm(
    val summary: SshUiSummary,
    val user: String = summary.user,
    val port: String = summary.port.toString(),
    val mode: SshMode = if (summary.hasPassword || summary.hasKey) SshMode.EXISTING else SshMode.PASSWORD,
    val password: SecretString = SecretString(""),
    val keyId: String? = summary.keyId,
    val useProxy: Boolean = summary.proxy != null,
    val proxyType: ProxyType = summary.proxy?.type ?: ProxyType.SOCKS5H,
    val proxyHost: String = summary.proxy?.host.orEmpty(),
    val proxyPort: String = (summary.proxy?.port ?: 1080).toString(),
    val proxyUser: String = summary.proxy?.user.orEmpty(),
    val proxyPassword: SecretString = SecretString(""),
)

internal sealed interface SshCheck {
    data class Verified(val summary: SshUiSummary) : SshCheck
    data class Challenge(val host: String, val port: Int, val algorithm: String, val actualFingerprint: String) : SshCheck
    data class Failed(val message: String) : SshCheck
}

/** Scoped to one sheet. Only projections leave this controller, never a vault record or key. */
internal class SshAccessController(
    private val container: AppContainer,
    private val host: String,
    private val name: String,
    private val recordId: String?,
    private val cloud: CloudMeta?,
) {
    private var verified: ServerRecord? = null

    fun invalidate() { verified = null }

    private fun VaultData.find(id: String?): ServerRecord? {
        if (id != null) {
            val record = servers.singleOrNull { it.id == id && ServerLibrary.matchesAddress(it.host, host) }
            return requireNotNull(record) { "Запись сервера изменилась. Откройте настройки заново." }
        }
        val target = cloud?.let { CloudRef(it, name, host, "", false) }
        return servers.filter {
            if (target == null) ServerLibrary.matchesAddress(it.host, host) else target.matches(it.cloud, it.host)
        }.sortedByDescending { it.cloud != null }.firstOrNull()
    }

    private fun VaultData.summary(record: ServerRecord?): SshUiSummary {
        val key = record?.sshPrivateKey?.takeUnless { it.isEmpty() }
        return SshUiSummary(
            record?.id, record?.sshUser ?: "root", record?.sshPort ?: Ssh.DEFAULT_PORT,
            record?.sshPassword?.isEmpty() == false,
            key?.let { availableSshKeys().firstOrNull { item -> item.privateKey == key }?.id }, key != null,
            record?.proxy?.let {
                ProxyView(it.type, it.host, it.port, it.username.orEmpty(), it.password?.isEmpty() == false)
            }, proxy != null,
        )
    }

    suspend fun load(): SshUiSummary = container.withVault { repository ->
        with(repository.load()) { summary(find(recordId)) }
    }

    suspend fun keys() = runCatchingNonCancellation {
        container.withVault { repository ->
            SshKeysState(repository.load().availableSshKeys().associate { it.id to it.name })
        }
    }.getOrElse { SshKeysState(failed = true) }

    private fun VaultData.resolve(form: SshForm): ServerRecord {
        val existing = find(form.summary.recordId)
        val base = existing ?: ServerRecord(name = name, host = host)
        require(ServerLibrary.matchesAddress(base.host, host)) { "Адрес VPS изменился. Обновите список серверов." }
        val selected = if (form.mode == SshMode.KEY) {
            requireNotNull(availableSshKeys().find { it.id == form.keyId }) { "Выберите ключ SSH." }
        } else null
        val password = when (form.mode) {
            SshMode.EXISTING -> base.sshPassword
            SshMode.PASSWORD -> form.password.takeUnless { it.isEmpty() } ?: base.sshPassword
            SshMode.KEY -> null
        }
        val proxyConfig = if (form.useProxy) {
            val address = form.proxyHost.trim().removeSurrounding("[", "]")
            SettingsValidator.host(address)
            val port = requireNotNull(form.proxyPort.toIntOrNull()) { "Проверьте порт прокси." }
            val user = form.proxyUser.trim().ifBlank { null }
            val previous = base.proxy?.takeIf {
                it.host == address && it.port == port && it.type == form.proxyType && it.username == user
            }
            ProxyConfig(form.proxyType, address, port, user, form.proxyPassword.takeUnless { it.isEmpty() } ?: previous?.password)
        } else null
        val keep = form.mode == SshMode.EXISTING
        val metadata = base.cloud
        val link = when {
            metadata == null -> cloud
            cloud != null && metadata.provider == cloud.provider &&
                metadata.instanceId == cloud.instanceId && metadata.accountId.isNullOrBlank() ->
                cloud.copy(provisioning = metadata.provisioning)
            else -> metadata
        }
        val result = base.copy(
            sshUser = form.user.trim(), sshPort = requireNotNull(form.port.toIntOrNull()) { "Проверьте порт SSH." },
            sshPassword = password, sshPrivateKey = if (keep) base.sshPrivateKey else selected?.privateKey,
            sshPassphrase = if (keep) base.sshPassphrase else selected?.passphrase,
            proxy = proxyConfig, cloud = link,
        )
        require(result.hasSsh) { "Введите пароль или выберите ключ SSH." }
        SettingsValidator.endpoint(result)
        return result
    }

    suspend fun check(form: SshForm, approved: String? = null): SshCheck {
        invalidate()
        return try {
            val (endpoint, factory, summary) = container.withVault { repository ->
                val data = repository.load()
                val record = data.resolve(form)
                val factory = SshSessionFactory(repository) { _, _, _, fp ->
                    container.lock.requireAccess()
                    approved != null && fp == approved
                }
                Triple(record.copy(proxy = record.proxy ?: data.proxy), factory, data.summary(record))
            }
            runInterruptible(Dispatchers.IO) { factory.checkConnection(endpoint) }
            container.lock.requireAccess()
            verified = endpoint
            SshCheck.Verified(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HostKeyVerificationException) {
            if (e.expectedFingerprint == null && approved == null) {
                SshCheck.Challenge(e.host, e.port, e.algorithm, e.actualFingerprint)
            } else SshCheck.Failed("Ключ SSH изменился. Соединение отклонено.")
        } catch (e: InstallError) {
            SshCheck.Failed(e.message.take(320))
        } catch (e: IllegalArgumentException) {
            SshCheck.Failed(e.message.orEmpty().take(320).ifBlank { "Проверьте параметры SSH." })
        } catch (_: Exception) {
            SshCheck.Failed("Не удалось проверить доступ SSH. Проверьте сеть и хранилище.")
        }
    }

    suspend fun save(form: SshForm): String {
        val checked = checkNotNull(verified)
        val id = container.withVault { repository ->
            val data = repository.load()
            val resolved = data.resolve(form)
            // Revalidate against the latest snapshot; a key or proxy may have changed since the check.
            val record = if (form.summary.recordId == null) {
                check(data.servers.none { it.id == checked.id || it.id == resolved.id })
                resolved.copy(id = checked.id, createdAt = checked.createdAt)
            } else resolved
            check(record.copy(proxy = record.proxy ?: data.proxy) == checked)
            val updated = if (form.summary.recordId == null) data.servers + record
            else data.servers.map { if (it.id == record.id) record else it }
            repository.save(data.copy(servers = updated))
            record.id
        }
        invalidate()
        return id
    }
}
