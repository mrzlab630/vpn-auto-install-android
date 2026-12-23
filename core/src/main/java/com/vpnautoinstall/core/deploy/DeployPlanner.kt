package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.config.CoreConfig.Profile
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.model.NaiveTransport
import com.vpnautoinstall.core.model.RealityTransport
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import java.net.InetAddress
import java.net.URI

object SettingsValidator {
    private val label = Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?")
    private val ipv6 = Regex("[a-fA-F0-9:.]+")
    private val profilePrefix = Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,31}")
    private val emailUser = Regex("[a-zA-Z0-9_+.-]{1,64}")

    fun host(value: String) {
        val parts = value.split('.')
        val valid = when {
            ':' in value -> ipv6.matches(value) && runCatching { InetAddress.getByName(value) }.isSuccess
            value.all { it.isDigit() || it == '.' } ->
                parts.size == 4 && parts.all { it.length in 1..3 && it.toIntOrNull() in 0..255 }
            else -> value.length <= 253 && parts.all(label::matches)
        }
        require(valid) { "Неверный адрес сервера." }
    }

    fun port(value: Int) {
        require(value in 1..65535) { "Порт должен быть от 1 до 65535." }
    }

    fun domain(value: String) {
        require(value.length <= 253 && '.' in value && value.split('.').all(label::matches) &&
            value.substringAfterLast('.').any { !it.isDigit() }) { "Неверное доменное имя." }
    }

    fun endpoint(server: ServerRecord) {
        host(server.host)
        port(server.sshPort)
        require(server.sshUser.isNotBlank() && server.sshUser.none { it.isISOControl() }) {
            "Не указан пользователь SSH."
        }
        server.proxy?.takeIf { it.host.isNotBlank() }?.let {
            host(it.host)
            port(it.port)
        }
    }

    private fun acme(email: String) {
        val user = email.substringBefore('@')
        require(email.length <= 254 && '@' in email && emailUser.matches(user) &&
            !user.startsWith('.') && !user.endsWith('.') && ".." !in user) { "Неверная почта ACME." }
        domain(email.substringAfter('@'))
    }

    private fun upstream(url: String, reverse: Boolean) {
        val uri = runCatching { URI(url) }.getOrNull()
        require(uri != null && uri.scheme in listOf("https", "http") && !uri.host.isNullOrEmpty() &&
            uri.userInfo == null && uri.fragment == null &&
            (!reverse || (uri.path in listOf("", "/") && uri.query == null))) {
            "Неверный адрес сайта маскировки."
        }
        if (uri.port != -1) port(uri.port)
    }

    fun listener(protocol: VpnProtocol, value: Int) {
        port(value)
        require(protocol != VpnProtocol.NAIVEPROXY || value != 80) {
            "Порт 80 зарезервирован для ACME."
        }
    }

    fun validate(settings: VpnSettings) = with(settings) {
        val kind = VpnProtocol.fromId(protocol)
        listener(kind, listenPort)
        require(profilePrefix.matches(prefix)) { "Неверный префикс профиля." }
        require(profileCount in Profile.MIN_PROFILES..Profile.MAX_PROFILES) {
            "Нужно от ${Profile.MIN_PROFILES} до ${Profile.MAX_PROFILES} профилей."
        }
        when (kind) {
            VpnProtocol.HYSTERIA2 -> {
                domain(domain)
                if (tlsMode == TlsMode.ACME) acme(acmeEmail)
                upstream(masqueradeUrl, reverse = false)
                port(hopStart)
                port(hopEnd)
                require(hopStart < hopEnd) { "Неверный диапазон смены портов." }
            }
            VpnProtocol.VLESS_REALITY -> {
                domain(realityDest)
                domain(realitySni)
                port(realityDestPort)
                require(settings.realityFingerprint.matches(Regex("[a-zA-Z0-9_-]{1,40}"))) {
                    "Неверный отпечаток клиента REALITY."
                }
                if (realityTransport == RealityTransport.XHTTP) {
                    require(xhttpMode in setOf("auto", "packet-up", "stream-up", "stream-one")) {
                        "Неверный режим XHTTP."
                    }
                    require(xhttpPath.startsWith('/') && xhttpPath.none { it.isWhitespace() || it.isISOControl() }) {
                        "Неверный путь XHTTP."
                    }
                }
            }
            VpnProtocol.NAIVEPROXY -> {
                domain(domain)
                acme(acmeEmail)
                if (reverseProxy.isNotEmpty()) upstream(reverseProxy, reverse = true)
            }
        }
    }
}

enum class DeployAction { INSTALL, CHECK, STATUS, DETECT, UNINSTALL }

class DeployPlan internal constructor(
    val action: DeployAction,
    val protocol: VpnProtocol?,
    val scriptBytes: ByteArray,
    private val arguments: String,
    val bundle: InstallBundle? = null,
    val donor: DonorPreflight? = null,
) {
    val isInstall get() = action == DeployAction.INSTALL
    val maxBytes: Int? get() = if (action == DeployAction.DETECT) Ssh.DETECT_OUTPUT_CAP_BYTES else null

    fun command(isRoot: Boolean, remoteDir: String? = null): String {
        if (!isInstall) return "bash -s -- $arguments"
        require(remoteDir != null && remoteDir.matches(Regex("/tmp/hy2-autoinstall-[0-9a-f]{32}"))) {
            "Неверный временный каталог."
        }
        return if (isRoot) "bash $remoteDir/${requireNotNull(protocol).installer}"
        else "bash -s -- --install $remoteDir"
    }

    // Under sudo the trusted program always comes from the app, not the user's writable upload.
    fun stdinBytes(isRoot: Boolean) = if (isRoot && isInstall) ByteArray(0) else scriptBytes
}

class DeployPlanner(private val scripts: ScriptAssembler) {
    fun planInstall(
        endpoint: ServerRecord,
        settings: VpnSettings = requireNotNull(endpoint.settings) { "Нет настроек VPN." },
        prepared: InstallBundle? = null,
    ): DeployPlan {
        SettingsValidator.endpoint(endpoint)
        val protocol = VpnProtocol.fromId(settings.protocol)
        val bundle = prepared?.also {
            SettingsValidator.validate(settings)
            require(it.protocol == protocol)
        } ?: ConfigBuilder.build(settings, ipv6 = ':' in endpoint.host)
        val donor = if (protocol == VpnProtocol.VLESS_REALITY) {
            DonorPreflight(settings.realityDest, settings.realityDestPort, settings.realitySni)
        } else null
        return DeployPlan(DeployAction.INSTALL, protocol, scripts.assembleInstaller(protocol), "", bundle, donor)
    }

    fun planCheck(protocol: VpnProtocol = VpnProtocol.HYSTERIA2) =
        DeployPlan(DeployAction.CHECK, protocol, scripts.assembleInstaller(protocol), "--check")

    fun planStatus(settings: VpnSettings): DeployPlan {
        val protocol = VpnProtocol.fromId(settings.protocol)
        SettingsValidator.listener(protocol, settings.listenPort)
        val args = when (protocol) {
            VpnProtocol.HYSTERIA2 -> "--status"
            VpnProtocol.VLESS_REALITY -> "--status ${settings.listenPort}"
            VpnProtocol.NAIVEPROXY -> {
                val transport = if (settings.naiveTransport == NaiveTransport.QUIC) "quic" else "https"
                "--status ${settings.listenPort} $transport"
            }
        }
        return DeployPlan(DeployAction.STATUS, protocol, scripts.assembleInstaller(protocol), args)
    }

    fun planDetect() = DeployPlan(DeployAction.DETECT, null, scripts.assembleDetector(), "--detect")

    fun planUninstall(protocol: VpnProtocol) =
        DeployPlan(DeployAction.UNINSTALL, protocol, scripts.assembleInstaller(protocol), "--uninstall")
}
