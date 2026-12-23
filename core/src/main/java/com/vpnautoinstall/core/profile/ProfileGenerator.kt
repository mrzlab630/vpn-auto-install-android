package com.vpnautoinstall.core.profile

import com.vpnautoinstall.core.config.CoreConfig.Profile as ProfileConfig
import com.vpnautoinstall.core.deploy.HysteriaBundle
import com.vpnautoinstall.core.deploy.InstallBundle
import com.vpnautoinstall.core.deploy.NaiveBundle
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.deploy.XrayBundle
import com.vpnautoinstall.core.model.Profile
import com.vpnautoinstall.core.model.RealityTransport
import com.vpnautoinstall.core.model.RemoteResult
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnSettings
import com.vpnautoinstall.core.util.HostPort
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

object ProfileGenerator {
    private const val HEX = "0123456789ABCDEF"
    private val pin = Regex("[0-9A-F]{64}")

    fun fitsQr(uri: String): Boolean = uri.length <= ProfileConfig.QR_MAX_BYTES && uri.all { it.code in 0x20..0x7e }

    // Encode each component, not the assembled URI. Form encoding would turn spaces into '+'.
    private fun quote(value: String) = buildString {
        for (byte in value.encodeToByteArray()) {
            val n = byte.toInt() and 255
            val c = n.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-._~") append(c)
            else append('%').append(HEX[n shr 4]).append(HEX[n and 15])
        }
    }

    fun buildProfiles(
        host: String,
        settings: VpnSettings,
        bundle: InstallBundle,
        remote: RemoteResult,
    ): List<Profile> = with(settings) {
        require(protocol == bundle.protocol.id && remote.protocol == protocol)
        require(profileCount in ProfileConfig.MIN_PROFILES..ProfileConfig.MAX_PROFILES && bundle.clients.size == profileCount) {
            "Число клиентов должно совпадать с числом профилей " +
                "(${ProfileConfig.MIN_PROFILES}–${ProfileConfig.MAX_PROFILES})."
        }
        SettingsValidator.port(listenPort)
        val address = if (bundle is NaiveBundle || bundle is HysteriaBundle && tlsMode == TlsMode.ACME) {
            domain.also(SettingsValidator::domain)
        } else {
            host.removeSurrounding("[", "]").also(SettingsValidator::host)
        }
        val authority = HostPort.format(address, listenPort)

        val fields = linkedMapOf<String, String>()
        val scheme = when (bundle) {
            is HysteriaBundle -> {
                fields["sni"] = domain
                if (tlsMode == TlsMode.SELF_SIGNED) {
                    require(pin.matches(remote.pinSha256)) { "Некорректный отпечаток сертификата Hysteria 2." }
                    fields["insecure"] = "1"
                    fields["pinSHA256"] = remote.pinSha256
                }
                if (obfuscate) {
                    fields["obfs"] = "salamander"
                    fields["obfs-password"] = requireNotNull(bundle.obfsPassword).reveal()
                }
                if (portHopping) fields["mport"] = "$hopStart-$hopEnd"
                "hysteria2"
            }
            is XrayBundle -> {
                fields["encryption"] = "none"
                if (realityTransport == RealityTransport.TCP) fields["flow"] = "xtls-rprx-vision"
                fields["security"] = "reality"
                fields["sni"] = realitySni
                fields["fp"] = realityFingerprint
                fields["pbk"] = bundle.publicKey
                fields["sid"] = bundle.shortId.reveal()
                fields["type"] = realityTransport.name.lowercase()
                if (realityTransport == RealityTransport.XHTTP) {
                    fields["path"] = xhttpPath
                    fields["mode"] = xhttpMode
                    fields["extra"] = buildJsonObject {
                        put("xPaddingBytes", "100-1000")
                        if (xhttpXmux) putJsonObject("xmux") {
                            put("maxConcurrency", "16-32")
                            put("hMaxRequestTimes", "600-900")
                            put("hMaxReusableSecs", "1800-3000")
                        }
                    }.toString()
                }
                "vless"
            }
            is NaiveBundle -> {
                fields["padding"] = "true"
                "naive+${naiveTransport.name.lowercase()}"
            }
        }
        val query = fields.entries.joinToString("&") { (key, value) -> "$key=${quote(value)}" }
        val slash = if (bundle is HysteriaBundle) "/" else ""
        // ConfigBuilder's insertion order is numeric (client1, …, client10), not lexicographic.
        bundle.clients.map { (name, credential) ->
            val encodedName = quote(name)
            val user = if (bundle is XrayBundle) "" else "$encodedName:"
            val uri = "$scheme://$user${quote(credential.reveal())}@$authority$slash?$query#$encodedName"
            require(fitsQr(uri)) { "Ссылка не помещается в QR-код." }
            val secret = SecretString(uri)
            Profile(name, protocol, config = secret, uri = secret)
        }
    }
}
