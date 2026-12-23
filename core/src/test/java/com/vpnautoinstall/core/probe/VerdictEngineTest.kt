package com.vpnautoinstall.core.probe

import com.vpnautoinstall.core.model.DetectedService
import com.vpnautoinstall.core.model.Headline
import com.vpnautoinstall.core.model.NaiveTransport
import com.vpnautoinstall.core.model.ProbeParam
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import com.vpnautoinstall.core.model.VpnStatus
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerdictEngineTest {
    private val ssh = ProbeParam("ssh", ProbeState.OK)
    private val ip = ProbeParam("direct_ip", ProbeState.OK, latencyMs = 12)
    private val tcp = ProbeParam("vpn_tcp", ProbeState.OK)
    private val down = ProbeParam("service", ProbeState.BAD, "inactive")
    private val noIp = ProbeParam("direct_ip", ProbeState.BAD, "timeout")
    private val cert = ProbeParam("tls_sni", ProbeState.WARN, "cert")
    private val udp = ProbeParam("vpn_udp", ProbeState.WARN, "no_reply")

    private fun expect(state: ProbeState, headline: Headline, verdict: String, vararg params: ProbeParam) {
        val result = VerdictEngine.synthesize(params.toList())
        assertEquals(state, result.state)
        assertEquals(headline, result.headline)
        assertEquals(verdict, result.verdict)
        assertEquals(params.toList(), result.params)
    }

    @Test fun missingOrFailedSshOverridesAllOtherSymptoms() {
        val external = "Только внешняя проверка (без SSH)"
        expect(ProbeState.SKIP, Headline.EXTERNAL, external, noIp)
        expect(ProbeState.SKIP, Headline.EXTERNAL, external, ProbeParam("ssh", ProbeState.SKIP, "no_ssh"), noIp, cert)
        expect(ProbeState.SKIP, Headline.ERROR, external, ProbeParam("ssh", ProbeState.BAD, "ssh_error"), down, noIp)
    }

    @Test fun vpsFailureWinsEvenIfTcpAndTlsDisagree() {
        for (failure in listOf(down, ProbeParam("socket", ProbeState.BAD, "no_socket"))) {
            expect(ProbeState.BAD, Headline.DOWN, "Проблема на VPS (служба/сокет не работают, не блокировка)",
                ssh, failure, noIp, tcp, cert.copy(reason = "dpi_timeout"))
        }
        val detected = DetectedService(true, true, true, emptyList(), "1", false)
        assertEquals(Headline.DOWN, VerdictEngine.detectorDiagnostics(ssh, ip, detected).headline)
    }

    @Test fun dpiRequiresSuccessfulVpnTcpAndWinsOverDirectPortFailure() {
        for (reason in listOf("dpi_eof", "dpi_timeout")) {
            val tls = cert.copy(reason = reason)
            expect(ProbeState.WARN, Headline.DPI, "Вероятна блокировка DPI/ТСПУ (TLS/SNI обрывается)",
                ssh, noIp, tcp, tls)
            expect(ProbeState.OK, Headline.OK, "Блокировка не выявлена", ssh, ip, tls)
        }
    }

    @Test fun directOrVpnPortFailureWinsOverUdpAndCertificate() {
        for (key in listOf("direct_ip", "vpn_tcp")) for (reason in listOf("timeout", "reset", "refused")) {
            expect(ProbeState.WARN, Headline.BLOCKED,
                "Возможна блокировка IP/порта или файрвол (с этого устройства недоступен)",
                ssh, noIp.copy(key = key, reason = reason), udp, cert)
        }
    }

    @Test fun udpRequiresReachableDirectIpAndWinsOverCertificate() {
        for (reason in listOf("no_reply", "icmp")) {
            expect(ProbeState.WARN, Headline.BLOCKED,
                "Возможна блокировка UDP/QUIC (ТСПУ или облачный файрвол)", ssh, ip, udp.copy(reason = reason), cert)
        }
        expect(ProbeState.OK, Headline.OK, "Блокировка не выявлена", ssh, udp)
    }

    @Test fun certificateProtocolSkipAndHealthyCasesAreDistinct() {
        for (reason in listOf("cert", "tls_proto")) {
            expect(ProbeState.WARN, Headline.CERT, "Проверьте сертификат и параметры TLS",
                ssh, ip, tcp, cert.copy(reason = reason))
        }
        expect(ProbeState.OK, Headline.OK, "Блокировка не выявлена", ssh, ip, tcp,
            ProbeParam("tls_sni", ProbeState.SKIP, "unsupported"))
        expect(ProbeState.OK, Headline.OK, "Блокировка не выявлена", ssh, ip,
            ProbeParam("vpn_udp", ProbeState.SKIP, "salamander"))
        expect(ProbeState.OK, Headline.OK, "Блокировка не выявлена", ssh, ip, tcp, ProbeParam("tls_sni", ProbeState.OK))
    }

    @Test fun naiveProxyQuicSkipsTcpAndTlsAndUsesQuicProbeOnly() {
        val udpServer = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val responder = thread(isDaemon = true) {
            udpServer.use { socket ->
                val incoming = DatagramPacket(ByteArray(2048), 2048)
                socket.receive(incoming)
                val reply = byteArrayOf(0x80.toByte(), 0, 0, 0, 0, 0, 0)
                socket.send(DatagramPacket(reply, reply.size, incoming.address, incoming.port))
            }
        }
        val settings = VpnSettings(
            protocol = VpnProtocol.NAIVEPROXY.id,
            naiveTransport = NaiveTransport.QUIC,
            domain = "example.com",
            port = udpServer.localPort,
        )
        val result = VerdictEngine.vpnDiagnostics(
            host = "127.0.0.1",
            settings = settings,
            status = VpnStatus(active = true, listening = true, portHopping = false, version = "1"),
            sshParam = ssh,
            directIpParam = ip,
            prober = DirectProber(object : DirectSocketProvider {}),
        )
        responder.join(2_000)
        val keys = result.params.map { it.key }.toSet()
        assertEquals(Headline.OK, result.headline)
        assertTrue("vpn_udp" in keys)
        assertTrue("vpn_tcp" !in keys)
        assertTrue("tls_sni" !in keys)
    }
}
