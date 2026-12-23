package com.vpnautoinstall.core.model

import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.util.HostPort
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
data class ServerRecord(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val sshPort: Int = Ssh.DEFAULT_PORT,
    val sshUser: String = "root",
    val sshPassword: SecretString? = null,
    val sshPrivateKey: SecretString? = null,
    val sshPassphrase: SecretString? = null,
    val hostKeyFingerprint: String? = null,
    val settings: VpnSettings? = null,
    val result: RemoteResult? = null,
    val cloud: CloudMeta? = null,
    val proxy: ProxyConfig? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val sshOnly: Boolean get() = settings == null && result == null
    val displayHost: String
        get() = if (sshOnly && sshPort != Ssh.DEFAULT_PORT) HostPort.format(host, sshPort) else HostPort.bracketIpv6(host)
    val protocolLabel: String get() = result?.protocol ?: settings?.protocol ?: "SSH"
}
