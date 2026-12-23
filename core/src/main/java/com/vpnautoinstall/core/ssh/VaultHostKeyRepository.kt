package com.vpnautoinstall.core.ssh

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.config.CoreConfig.Vault
import com.vpnautoinstall.core.crypto.Ed25519Keys
import com.vpnautoinstall.core.vault.VaultRepository
import java.util.Base64

typealias HostKeyTrust = (host: String, port: Int, algorithm: String, fingerprint: String) -> Boolean

/** A single pin per host and port. Changing algorithms must not bypass a pin. */
class VaultHostKeyRepository(
    private val vault: VaultRepository,
    private val expectedFingerprint: String? = null,
    private val onUnknownHostKey: HostKeyTrust = { _, _, _, _ -> false },
) : HostKeyRepository {
    internal var rejection: HostKeyVerificationException? = null
        private set

    override fun check(host: String, key: ByteArray): Int = synchronized(pinLock) {
        rejection = null
        val (name, port) = endpoint(host)
        val address = address(name, port)
        val algorithm = HostKey(host, key).type
        val actual = Ed25519Keys.sha256Fingerprint(key)
        val pins = vault.loadKnownHosts()
        val known = pins[address]?.let { Ed25519Keys.sha256Fingerprint(Base64.getDecoder().decode(it)) }
        val mismatch = listOfNotNull(known, expectedFingerprint).firstOrNull { it != actual }
        when {
            mismatch != null -> {
                rejection = HostKeyVerificationException(name, port, algorithm, actual, mismatch)
                HostKeyRepository.CHANGED
            }
            known != null -> HostKeyRepository.OK
            expectedFingerprint == null && !onUnknownHostKey(name, port, algorithm, actual) -> {
                rejection = HostKeyVerificationException(name, port, algorithm, actual)
                HostKeyRepository.NOT_INCLUDED
            }
            else -> {
                vault.saveKnownHosts(pins + (address to Base64.getEncoder().encodeToString(key)))
                HostKeyRepository.OK
            }
        }
    }

    override fun getKnownHostsRepositoryID() = Vault.KNOWN_HOSTS_STORE
    override fun getHostKey(): Array<HostKey> = getHostKey(null, null)

    override fun getHostKey(host: String?, type: String?): Array<HostKey> {
        val filter = host?.let { endpoint(it) }?.let { (name, port) -> address(name, port) }
        return vault.loadKnownHosts().mapNotNull { (name, encoded) ->
            if (filter != null && name != filter) return@mapNotNull null
            HostKey(name, Base64.getDecoder().decode(encoded)).takeIf { type == null || it.type == type }
        }.toTypedArray()
    }

    // Only check() with explicit consent or a matching pre-provisioned pin can modify trust.
    override fun add(hostkey: HostKey, userinfo: UserInfo?) = Unit
    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit

    private fun endpoint(value: String): Pair<String, Int> {
        val match = nonStandardPort.matchEntire(value)
        return if (match == null) value to Ssh.DEFAULT_PORT
        else match.groupValues[1] to match.groupValues[2].toInt()
    }

    private fun address(host: String, port: Int) =
        if (port == Ssh.DEFAULT_PORT) host.lowercase() else "[${host.lowercase()}]:$port"

    private companion object {
        val nonStandardPort = Regex("""\[(.+)]:(\d+)""")
        val pinLock = Any()
    }
}
