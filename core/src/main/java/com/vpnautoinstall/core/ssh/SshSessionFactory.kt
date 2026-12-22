package com.vpnautoinstall.core.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.crypto.Ed25519Keys
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.net.ProxyException
import com.vpnautoinstall.core.net.ProxyTunnel
import com.vpnautoinstall.core.vault.VaultRepository
import com.vpnautoinstall.core.vault.VaultSshKey
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.util.Base64

data class SshPublicInfo(val name: String, val fingerprint: String, val publicKey: String)

fun VaultSshKey.publicInfo(): SshPublicInfo {
    val pem = privateKey.reveal().encodeToByteArray()
    val password = passphrase?.reveal()?.encodeToByteArray()
    try {
        val pair = KeyPair.load(JSch(), pem, null)
        try {
            if (pair.isEncrypted) require(password != null && pair.decrypt(password))
            val blob = requireNotNull(pair.publicKeyBlob)
            val publicKey = "${pair.keyTypeString} ${Base64.getEncoder().encodeToString(blob)}"
            return SshPublicInfo(name, Ed25519Keys.sha256Fingerprint(blob), publicKey)
        } finally {
            pair.dispose()
        }
    } finally {
        pem.fill(0)
        password?.fill(0)
    }
}

class SshSessionFactory(
    private val vault: VaultRepository,
    private val onUnknownHostKey: HostKeyTrust = { _, _, _, _ -> false },
) {
    fun checkConnection(endpoint: ServerRecord) {
        connect(endpoint).disconnect()
    }

    fun connect(serverId: String): Session {
        val snapshot = vault.load()
        val endpoint = snapshot.servers.firstOrNull { it.id == serverId }
            ?: throw InstallError("ssh", "Сервер не найден в хранилище.")
        return connect(endpoint.copy(proxy = endpoint.proxy ?: snapshot.proxy))
    }

    /** The caller owns the returned session and must disconnect it in finally. */
    fun connect(endpoint: ServerRecord): Session {
        SettingsValidator.endpoint(endpoint)
        val pins = VaultHostKeyRepository(vault, endpoint.hostKeyFingerprint, onUnknownHostKey)
        val jsch = JSch().apply { setHostKeyRepository(pins) }
        val key = endpoint.sshPrivateKey?.takeUnless { it.isEmpty() }
        val password = endpoint.sshPassword?.takeUnless { it.isEmpty() }
        if (key == null && password == null) throw InstallError("ssh", "Укажите пароль или закрытый ключ SSH.")
        var session: Session? = null
        try {
            if (key != null) {
                val bytes = key.reveal().encodeToByteArray()
                val passphrase = endpoint.sshPassphrase?.reveal()?.encodeToByteArray()
                try {
                    jsch.addIdentity("vault-key", bytes, null, passphrase)
                } catch (_: JSchException) {
                    throw InstallError("ssh", "Не удалось прочитать ключ SSH. Проверьте ключ и парольную фразу.")
                } finally {
                    bytes.fill(0)
                    passphrase?.fill(0)
                }
            }
            session = jsch.getSession(endpoint.sshUser, endpoint.host, endpoint.sshPort)
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", if (key == null) "password" else "publickey")
            if (key == null) session.setPassword(requireNotNull(password).reveal())
            endpoint.proxy?.takeIf { it.host.isNotBlank() }?.let {
                session.setProxy(ProxyTunnel.asJschProxy(it, CONNECT_TIMEOUT))
            }
            session.connect(CONNECT_TIMEOUT)
            return session
        } catch (e: Exception) {
            session?.disconnect()
            throw pins.rejection ?: sshError(e)
        } finally {
            jsch.removeAllIdentity()
        }
    }
}

internal const val CONNECT_TIMEOUT = 15_000

/** Library exception text can include host banners, credentials or arbitrary server output. */
internal fun sshError(error: Exception): InstallError {
    if (error is InstallError) return error
    val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
    val proxy = causes.filterIsInstance<ProxyException>().firstOrNull()
    val message = when {
        proxy != null -> proxy.message.orEmpty()
        causes.any { it is GeneralSecurityException } -> "Не удалось проверить ключ сервера в хранилище."
        causes.any { it is UnknownHostException } -> "Не удалось определить адрес сервера SSH."
        causes.any { it is SocketTimeoutException || it.message?.contains("timeout", true) == true } ->
            "Истекло время ожидания SSH."
        causes.any { it is ConnectException } -> "Не удалось подключиться к порту SSH."
        causes.any { it is JSchException && it.message?.contains("auth", true) == true } ->
            "Ошибка входа по SSH. Проверьте пользователя, пароль или ключ."
        else -> "Ошибка соединения SSH. Проверьте доступность сервера и параметры подключения."
    }
    return InstallError("ssh", message)
}
