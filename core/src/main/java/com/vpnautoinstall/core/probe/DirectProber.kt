package com.vpnautoinstall.core.probe

import android.os.Build
import com.vpnautoinstall.core.config.CoreConfig.Probe
import com.vpnautoinstall.core.model.ProbeParam
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.InetSocketAddress
import java.net.PortUnreachableException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket

/** Blocking probes. The caller supplies the IO dispatcher and the device network, never an SSH proxy. */
class DirectProber(private val sockets: DirectSocketProvider) {
    private class Budget(private val timeoutMs: Int) {
        private val start = System.nanoTime()
        fun elapsedMs() = (System.nanoTime() - start) / 1_000_000
        fun remaining(): Int {
            val left = timeoutMs - elapsedMs()
            if (left <= 0) throw SocketTimeoutException()
            return left.toInt()
        }
    }

    private fun addresses(host: String, port: Int): List<InetSocketAddress> {
        if (host.isBlank()) throw UnknownHostException()
        val ips = sockets.resolveAll(host)
        if (ips.isEmpty()) throw UnknownHostException()
        return ips.map { InetSocketAddress(it, port) }
    }

    private inline fun <T> connected(host: String, port: Int, budget: Budget, block: (Socket) -> T): T {
        var failure: IOException? = null
        for (target in addresses(host, port)) {
            sockets.createTcpSocket().use { socket ->
                try {
                    socket.connect(target, budget.remaining())
                } catch (e: IOException) {
                    failure = e
                    return@use
                }
                // Retry a failed address, never a failed TLS handshake.
                return block(socket)
            }
        }
        throw checkNotNull(failure)
    }

    fun probeTcp(host: String, port: Int, key: String = "direct_ip", timeoutMs: Int = Probe.TCP_TIMEOUT_MS): ProbeParam {
        val budget = Budget(timeoutMs)
        return try {
            connected(host, port, budget) {
                ProbeParam(key, ProbeState.OK, detail = "TCP · $port", latencyMs = budget.elapsedMs())
            }
        } catch (e: Exception) {
            val (reason, message) = when {
                e is UnknownHostException -> "dns" to "Ошибка DNS"
                e is SocketTimeoutException || e.mentions("ETIMEDOUT") -> "timeout" to "Тайм-аут"
                e.mentions("reset") -> "reset" to "Сброс соединения"
                e is ConnectException && e.mentions("refused") -> "refused" to "Отказ в соединении"
                else -> "oserror" to "Ошибка сети"
            }
            ProbeParam(key, ProbeState.BAD, reason, "$message · $port", budget.elapsedMs())
        }
    }

    fun probeTls(host: String, settings: VpnSettings, timeoutMs: Int = Probe.TLS_BUDGET_MS): ProbeParam {
        val unsupported = ProbeParam("tls_sni", ProbeState.SKIP, "unsupported",
            "TLS 1.3 и ALPN требуют Android 10+ (best effort)")
        if (Build.VERSION.SDK_INT < 29) return unsupported
        val sni = if (settings.protocol == VpnProtocol.VLESS_REALITY.id) settings.realitySni
            else settings.sni.ifBlank { settings.domain }
        if (sni.isBlank()) return ProbeParam("tls_sni", ProbeState.SKIP, "no_sni", "Не задано имя SNI")
        val budget = Budget(timeoutMs)
        val port = settings.listenPort
        var handshaking = false
        return try {
            connected(host, port, budget) { raw ->
                val factory = sockets.createSslSocketFactory()
                (factory.createSocket(raw, sni, port, true) as SSLSocket).use { tls ->
                    if ("TLSv1.3" !in tls.supportedProtocols) return unsupported
                    tls.enabledProtocols = arrayOf("TLSv1.3")
                    tls.sslParameters = tls.sslParameters.apply {
                        endpointIdentificationAlgorithm = "HTTPS"
                        serverNames = listOf(SNIHostName(sni))
                        applicationProtocols = Probe.ALPN_PROTOCOLS.toTypedArray()
                    }
                    tls.soTimeout = budget.remaining()
                    handshaking = true
                    tls.startHandshake()
                    budget.remaining()
                    handshaking = false
                    val alpn = tls.applicationProtocol.orEmpty()
                    val ok = tls.session.protocol == "TLSv1.3" && alpn == "h2"
                    if (ok) ProbeParam("tls_sni", ProbeState.OK, detail = "TLS 1.3 · h2", latencyMs = budget.elapsedMs())
                    else ProbeParam("tls_sni", ProbeState.WARN, "tls_proto",
                        if (alpn == "http/1.1") "HTTP/1.1 вместо h2" else "Не согласованы TLS 1.3 и h2", budget.elapsedMs())
                }
            }
        } catch (_: UnsupportedOperationException) {
            unsupported
        } catch (e: Exception) {
            val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
            val reason = when {
                causes.any { it is CertificateException || it is CertPathValidatorException ||
                    it is SSLPeerUnverifiedException || it.mentions("certificate") } -> "cert"
                handshaking && causes.any { it is SocketTimeoutException || it.mentions("timed out") } -> "dpi_timeout"
                handshaking && causes.any { it is EOFException || it.mentions("reset") ||
                    it.mentions("closed") || it.mentions("EOF") || it.mentions("terminated the handshake") } -> "dpi_eof"
                e is SSLException || e is IllegalArgumentException -> "tls_proto"
                else -> "oserror"
            }
            ProbeParam("tls_sni", ProbeState.WARN, reason, "TLS 1.3 · SNI · h2", budget.elapsedMs())
        }
    }

    fun probeQuic(host: String, settings: VpnSettings, timeoutMs: Int = Probe.QUIC_REPLY_TIMEOUT_MS): ProbeParam {
        if (settings.protocol == VpnProtocol.HYSTERIA2.id && settings.obfuscate) {
            return ProbeParam("vpn_udp", ProbeState.SKIP, "salamander", "Включён Salamander")
        }
        val port = settings.listenPort
        val detail = "UDP · $port"
        val budget = Budget(timeoutMs)
        return try {
            val targets = addresses(host, port)
            var lastError: Exception? = null
            var nonQuicReply = false
            for ((index, target) in targets.withIndex()) {
                val remaining = budget.remaining()
                val attemptTimeout = maxOf(1, remaining / (targets.size - index))
                try {
                    sockets.createUdpSocket().use { socket ->
                        socket.connect(target) // accept datagrams only from the probed address and port
                        val request = versionNegotiationRequest()
                        socket.soTimeout = attemptTimeout
                        socket.send(DatagramPacket(request, request.size, target))
                        val response = DatagramPacket(ByteArray(1500), 1500)
                        socket.receive(response)
                        if (response.length > 0 && (response.data[0].toInt() and 0x80) != 0) {
                            return ProbeParam("vpn_udp", ProbeState.OK, detail = detail, latencyMs = budget.elapsedMs())
                        }
                        nonQuicReply = true
                    }
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (nonQuicReply) {
                ProbeParam("vpn_udp", ProbeState.WARN, "not_quic", detail, budget.elapsedMs())
            } else {
                throw checkNotNull(lastError)
            }
        } catch (e: Exception) {
            val reason = when (e) {
                is SocketTimeoutException -> "no_reply"
                is PortUnreachableException -> "icmp"
                is UnknownHostException -> "dns"
                else -> "oserror"
            }
            ProbeParam("vpn_udp", ProbeState.WARN, reason, detail, budget.elapsedMs())
        }
    }

    private fun versionNegotiationRequest(): ByteArray {
        // RFC 9000 reserved version; two independent 8-byte connection IDs, then zero padding.
        val packet = ByteArray(Probe.QUIC_DATAGRAM_BYTES)
        packet[0] = 0xc0.toByte()
        ByteBuffer.wrap(packet).putInt(1, Probe.QUIC_RESERVED_VERSION)
        packet[5] = 8
        packet[14] = 8
        val ids = ByteArray(16).also { SecureRandom().nextBytes(it) }
        ids.copyInto(packet, 6, 0, 8)
        ids.copyInto(packet, 15, 8, 16)
        return packet
    }

    private fun Throwable.mentions(token: String) = message?.contains(token, ignoreCase = true) == true
}
