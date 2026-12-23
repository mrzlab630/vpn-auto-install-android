package com.vpnautoinstall.core.model

import com.vpnautoinstall.core.config.CoreConfig.Profile as ProfileConfig
import kotlinx.serialization.Serializable

enum class VpnProtocol(val id: String, val installer: String) {
    HYSTERIA2("hysteria2", "remote_install.sh"),
    VLESS_REALITY("vless_reality", "remote_install_xray.sh"),
    NAIVEPROXY("naiveproxy", "remote_install_naive.sh");

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("Неизвестный протокол VPN.")
    }
}

@Serializable enum class TlsMode { SELF_SIGNED, ACME }
@Serializable enum class RealityTransport { TCP, XHTTP }
@Serializable enum class NaiveTransport { HTTPS, QUIC }
@Serializable enum class StaticPage { STUDIO, JOURNAL, LIBRARY, GARDEN, GALLERY }

@Serializable
data class VpnSettings(
    val protocol: String,
    val port: Int? = null,
    val domain: String = "",
    val sni: String = "",
    val dns: List<String> = emptyList(),
    val mtu: Int? = null,
    val clientName: String = "",
    val prefix: String = "client",
    val profileCount: Int = ProfileConfig.MIN_PROFILES,
    val reinstall: Boolean = false,
    val tlsMode: TlsMode = TlsMode.SELF_SIGNED,
    val acmeEmail: String = "",
    val masqueradeUrl: String = "https://www.example.com/",
    val obfuscate: Boolean = false,
    val portHopping: Boolean = false,
    val hopStart: Int = 20000,
    val hopEnd: Int = 50000,
    val realityDest: String = "",
    val realityDestPort: Int = 443,
    val realityTransport: RealityTransport = RealityTransport.TCP,
    val xhttpPath: String = "/",
    val naiveTransport: NaiveTransport = NaiveTransport.HTTPS,
    val staticPage: StaticPage = StaticPage.STUDIO,
    val reverseProxy: String = "",
    val realityFingerprint: String = "chrome",
    val xhttpMode: String = "auto",
    val xhttpXmux: Boolean = false,
) {
    val listenPort: Int get() = port ?: ProfileConfig.DEFAULT_LISTEN_PORT
    val realitySni: String get() = sni.ifEmpty { realityDest }
}

@Serializable
data class Profile(
    val name: String,
    val protocol: String,
    val config: SecretString,
    val uri: SecretString? = null,
)

sealed interface DeployResult

@Serializable
data class RemoteResult(
    val protocol: String,
    val profiles: List<Profile> = emptyList(),
    val publicKey: String? = null,
    val privateKey: SecretString? = null,
    val clientId: SecretString? = null,
    val subscriptionUrl: SecretString? = null,
    val version: String = "",
    val pinSha256: String = "",
    val backupPath: String = "",
    val publicIp: String = "",
    val removed: Boolean = false,
) : DeployResult

data class VpnStatus(
    val active: Boolean,
    val listening: Boolean,
    val portHopping: Boolean,
    val version: String,
) : DeployResult

data class DetectedService(
    val configPresent: Boolean,
    val unitPresent: Boolean,
    val active: Boolean,
    val listeningPorts: List<String>,
    val version: String,
    val portHopping: Boolean,
)

data class DetectionReport(val services: Map<VpnProtocol, DetectedService>) : DeployResult
