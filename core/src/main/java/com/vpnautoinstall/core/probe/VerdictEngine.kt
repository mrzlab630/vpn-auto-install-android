package com.vpnautoinstall.core.probe

import com.vpnautoinstall.core.config.CoreConfig.Profile
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.model.DetectedService
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.Headline
import com.vpnautoinstall.core.model.NaiveTransport
import com.vpnautoinstall.core.model.ProbeParam
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import com.vpnautoinstall.core.model.VpnStatus

object VerdictEngine {
    /** Ordered, deterministic rules. Never infer filtering from a failed SSH check alone. */
    fun synthesize(params: List<ProbeParam>): Diagnostics {
        val evidence = params.associateBy { it.key }
        val ssh = evidence["ssh"]
        val direct = evidence["direct_ip"]
        val tcp = evidence["vpn_tcp"]
        val tls = evidence["tls_sni"]
        val unreachable = setOf("timeout", "reset", "refused")
        fun verdict(state: ProbeState, headline: Headline, text: String) =
            Diagnostics(state, headline, text, params.toList())

        return when {
            ssh?.state != ProbeState.OK -> verdict(
                ProbeState.SKIP, if (ssh?.reason == "ssh_error") Headline.ERROR else Headline.EXTERNAL,
                "Только внешняя проверка (без SSH)",
            )
            evidence["service"]?.reason == "inactive" || evidence["socket"]?.reason == "no_socket" ->
                verdict(ProbeState.BAD, Headline.DOWN, "Проблема на VPS (служба/сокет не работают, не блокировка)")
            tcp?.state == ProbeState.OK && tls?.reason in setOf("dpi_eof", "dpi_timeout") ->
                verdict(ProbeState.WARN, Headline.DPI, "Вероятна блокировка DPI/ТСПУ (TLS/SNI обрывается)")
            direct?.reason in unreachable || tcp?.reason in unreachable ->
                verdict(ProbeState.WARN, Headline.BLOCKED, "Возможна блокировка IP/порта или файрвол (с этого устройства недоступен)")
            evidence["vpn_udp"]?.reason in setOf("no_reply", "icmp") && direct?.state == ProbeState.OK ->
                verdict(ProbeState.WARN, Headline.BLOCKED, "Возможна блокировка UDP/QUIC (ТСПУ или облачный файрвол)")
            tls?.reason in setOf("cert", "tls_proto") ->
                verdict(ProbeState.WARN, Headline.CERT, "Проверьте сертификат и параметры TLS")
            else -> verdict(ProbeState.OK, Headline.OK, "Блокировка не выявлена")
        }
    }

    fun vpnDiagnostics(
        host: String,
        settings: VpnSettings,
        status: VpnStatus?,
        sshParam: ProbeParam,
        directIpParam: ProbeParam,
        prober: DirectProber,
    ): Diagnostics = synthesize(buildList {
        add(sshParam)
        if (status != null) {
            add(service(status.active))
            add(socket(status.listening, "Порт ${settings.listenPort}"))
            if (settings.portHopping) {
                add(if (status.portHopping) ProbeParam("hopping", ProbeState.OK, detail = "Включена")
                    else ProbeParam("hopping", ProbeState.WARN, "no_hopping", "Не обнаружена"))
            }
        }
        add(directIpParam)
        val hy2 = settings.protocol == VpnProtocol.HYSTERIA2.id
        val naiveQuic = settings.protocol == VpnProtocol.NAIVEPROXY.id && settings.naiveTransport == NaiveTransport.QUIC
        if (!hy2 && !naiveQuic) {
            val tcp = prober.probeTcp(host, settings.listenPort, "vpn_tcp")
            add(tcp)
            add(if (tcp.state == ProbeState.OK) prober.probeTls(host, settings)
                else ProbeParam("tls_sni", ProbeState.SKIP, "no_tcp", "TCP недоступен"))
        }
        if (hy2 || naiveQuic) add(prober.probeQuic(host, settings))
    })

    fun detectorDiagnostics(
        sshParam: ProbeParam,
        directIpParam: ProbeParam,
        detectedService: DetectedService?,
    ): Diagnostics = synthesize(buildList {
        add(sshParam)
        if (detectedService != null) {
            add(service(detectedService.active))
            val ports = detectedService.listeningPorts
            add(socket(ports.isNotEmpty(), ports.joinToString()))
        } else if (sshParam.state == ProbeState.OK) {
            add(ProbeParam("service", ProbeState.SKIP, "not_detected", "VPN не обнаружен"))
        }
        add(directIpParam)
    })

    fun externalOnly(
        host: String,
        sshPort: Int = Ssh.DEFAULT_PORT,
        vpnPort: Int = Profile.DEFAULT_LISTEN_PORT,
        prober: DirectProber,
    ): Diagnostics = synthesize(listOf(
        ProbeParam("ssh", ProbeState.SKIP, "no_ssh", "Нет данных SSH"),
        prober.probeTcp(host, sshPort),
        prober.probeTcp(host, vpnPort, "vpn_tcp"),
    ))

    private fun service(active: Boolean) =
        if (active) ProbeParam("service", ProbeState.OK, detail = "Работает")
        else ProbeParam("service", ProbeState.BAD, "inactive", "Остановлена")

    private fun socket(listening: Boolean, ports: String) =
        if (listening) ProbeParam("socket", ProbeState.OK, detail = ports)
        else ProbeParam("socket", ProbeState.BAD, "no_socket", "Нет слушающего сокета")
}
