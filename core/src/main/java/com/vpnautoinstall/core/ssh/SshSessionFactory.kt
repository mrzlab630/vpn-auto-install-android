package com.vpnautoinstall.core.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import com.vpnautoinstall.core.config.CoreConfig.Ssh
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
import java.util.concurrent.atomic.AtomicBoolean

internal val BC_ALGORITHMS = mapOf(
    "xdh" to "com.jcraft.jsch.bc.XDH",
    "ssh-ed25519" to "com.jcraft.jsch.bc.SignatureEd25519",
    "ssh-ed448" to "com.jcraft.jsch.bc.SignatureEd448",
    "keypairgen.eddsa" to "com.jcraft.jsch.bc.KeyPairGenEdDSA",
)

// KeyPair.load uses JSch's static registry before a session exists. No JCE provider changes.
private fun configuredJsch(): JSch {
    BC_ALGORITHMS.forEach { (name, implementation) -> JSch.setConfig(name, implementation) }
    return JSch()
}

internal fun preferredAuthentications(hasKey: Boolean) =
    if (hasKey) "publickey,password,keyboard-interactive" else "password,keyboard-interactive"

internal class OneShotKeyboardInteractive(private val password: String?) : UserInfo, UIKeyboardInteractive {
    private val used = AtomicBoolean()

    override fun getPassword(): String? = password?.takeIf { it.isNotEmpty() && used.compareAndSet(false, true) }
    override fun promptKeyboardInteractive(
        destination: String?, name: String?, instruction: String?, prompt: Array<out String>, echo: BooleanArray,
    ): Array<String>? = when (prompt.size) {
        0 -> emptyArray()
        1 -> if (echo.singleOrNull() == false) getPassword()?.let { arrayOf(it) } else null
        else -> null
    }

    override fun getPassphrase(): String? = null
    override fun promptPassword(message: String?) = false
    override fun promptPassphrase(message: String?) = false
    override fun promptYesNo(message: String?) = false
    override fun showMessage(message: String?) = Unit
    override fun toString() = "OneShotKeyboardInteractive(••••••)"
}

data class SshPublicInfo(val name: String, val fingerprint: String, val publicKey: String)

fun VaultSshKey.publicInfo(): SshPublicInfo {
    val pem = privateKey.reveal().encodeToByteArray()
    val password = passphrase?.reveal()?.encodeToByteArray()
    try {
        val pair = KeyPair.load(configuredJsch(), pem, null)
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

    /** The caller owns the returned session and must disconnect it in finally. */
    fun connect(endpoint: ServerRecord): Session {
        SettingsValidator.endpoint(endpoint)
        val pins = VaultHostKeyRepository(vault, endpoint.hostKeyFingerprint, onUnknownHostKey)
        val jsch = configuredJsch().apply { setHostKeyRepository(pins) }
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
            BC_ALGORITHMS.forEach { (name, implementation) -> session.setConfig(name, implementation) }
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", preferredAuthentications(key != null))
            session.setUserInfo(OneShotKeyboardInteractive(password?.reveal()))
            if (password != null) session.setPassword(password.reveal())
            endpoint.proxy?.takeIf { it.host.isNotBlank() }?.let {
                session.setProxy(ProxyTunnel.asJschProxy(it, Ssh.CONNECT_TIMEOUT_MS))
            }
            session.connect(Ssh.CONNECT_TIMEOUT_MS)
            return session
        } catch (e: Exception) {
            session?.disconnect()
            throw pins.rejection ?: sshError(e)
        } finally {
            session?.setUserInfo(null)
            jsch.removeAllIdentity()
        }
    }
}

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
