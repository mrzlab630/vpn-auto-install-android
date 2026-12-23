package com.vpnautoinstall.core.probe

import com.vpnautoinstall.core.model.Headline
import com.vpnautoinstall.core.model.ProbeParam
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import com.vpnautoinstall.core.model.VpnStatus
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectProberTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val prober = DirectProber(object : DirectSocketProvider {
        override fun resolveAll(host: String) = arrayOf(loopback)
    })
    private val hy2 = VpnSettings(VpnProtocol.HYSTERIA2.id)

    @Test fun directTcpReachesLoopbackAndClosesSocket() {
        ServerSocket(0, 1, loopback).use { server ->
            server.soTimeout = 2_000
            val result = prober.probeTcp("local.test", server.localPort)
            assertEquals("direct_ip", result.key)
            assertEquals(ProbeState.OK, result.state)
            assertTrue(checkNotNull(result.latencyMs) >= 0)
            server.accept().use {
                it.soTimeout = 2_000
                assertEquals(-1, it.getInputStream().read())
            }
        }
    }

    private fun quicReply(firstByte: Int): ProbeParam = DatagramSocket(0, loopback).use { peer ->
        peer.soTimeout = 2_000
        val received = FutureTask {
            val packet = DatagramPacket(ByteArray(1500), 1500)
            peer.receive(packet)
            peer.send(DatagramPacket(byteArrayOf(firstByte.toByte()), 1, packet.socketAddress))
            packet.data.copyOf(packet.length)
        }
        thread(isDaemon = true) { received.run() }
        val result = prober.probeQuic("local.test", hy2.copy(port = peer.localPort))
        val data = received.get(3, TimeUnit.SECONDS)
        assertEquals(1200, data.size)
        assertArrayEquals(byteArrayOf(0xc0.toByte(), 10, 10, 10, 10, 8), data.copyOfRange(0, 6))
        assertEquals(8, data[14].toInt())
        assertTrue(data.drop(23).all { it == 0.toByte() })
        result
    }

    @Test fun quicChecksLongHeaderAndRecognizesSilence() {
        assertEquals(ProbeState.OK, quicReply(0x80).state)
        assertEquals("not_quic", quicReply(0x40).reason)
        DatagramSocket(0, loopback).use { peer ->
            val silent = prober.probeQuic("local.test", hy2.copy(port = peer.localPort), timeoutMs = 150)
            assertEquals("no_reply", silent.reason)
        }
    }

    @Test fun salamanderSkipsBeforeDnsAndDoesNotProbeTcpOnUdpOnlyHy2() {
        val noNetwork = DirectProber(object : DirectSocketProvider {
            override fun resolveAll(host: String): Array<InetAddress> = throw AssertionError("Unexpected DNS")
        })
        val result = VerdictEngine.vpnDiagnostics(
            "local.test", hy2.copy(obfuscate = true), VpnStatus(true, true, false, "2"),
            ProbeParam("ssh", ProbeState.OK), ProbeParam("direct_ip", ProbeState.OK), noNetwork,
        )
        assertEquals(Headline.OK, result.headline)
        assertEquals(listOf("ssh", "service", "socket", "direct_ip", "vpn_udp"), result.params.map { it.key })
        assertEquals(ProbeState.SKIP, result.params.last().state)
        assertEquals("salamander", result.params.last().reason)
    }

    @Test fun fleetPublishesSnapshotsInCompletionOrderWithAtMostFourProbes() = runBlocking {
        val servers = List(13) { ServerRecord(id = "$it", name = "test", host = "local.test") }
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val fourStarted = CompletableDeferred<Unit>()
        val updates = mutableListOf<BatchProgress>()
        withTimeout(5_000) {
            FleetBatchRunner().run(servers, { updates.add(it) }) { server ->
                val concurrent = active.incrementAndGet()
                try {
                    peak.updateAndGet { maxOf(it, concurrent) }
                    if (concurrent == 4) fourStarted.complete(Unit)
                    fourStarted.await()
                    delay(5)
                    if (server.id == "5") error("isolated failure")
                    VerdictEngine.synthesize(listOf(ProbeParam("ssh", ProbeState.OK)))
                } finally {
                    active.decrementAndGet()
                }
            }
        }
        assertEquals(4, peak.get())
        assertEquals(0, active.get())
        assertEquals((0..servers.size).toList(), updates.map { it.completed })
        assertTrue(updates.all { it.total == servers.size && it.results.size == it.completed })
        assertEquals(servers.map { it.id }.toSet(), updates.last().results.keys)
        assertEquals(Headline.ERROR, updates.last().results["5"]?.headline)
        assertEquals(12, updates.last().results.values.count { it.headline == Headline.OK })
    }

    @Test fun quicFallsBackToSecondResolvedAddressWithinOverallBudget() {
        val responder = DatagramSocket(0, loopback)
        val serverThread = thread(isDaemon = true) {
            responder.use { socket ->
                val incoming = DatagramPacket(ByteArray(2048), 2048)
                socket.receive(incoming)
                val reply = byteArrayOf(0x80.toByte(), 0, 0, 0, 0, 0, 0)
                socket.send(DatagramPacket(reply, reply.size, incoming.address, incoming.port))
            }
        }
        val silent = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 2))
        val dualStackProber = DirectProber(object : DirectSocketProvider {
            override fun resolveAll(host: String) = arrayOf(silent, loopback)
        })
        val result = dualStackProber.probeQuic("dual.test", hy2.copy(port = responder.localPort), timeoutMs = 1_500)
        serverThread.join(2_000)
        assertEquals(ProbeState.OK, result.state)
        assertEquals("vpn_udp", result.key)
    }
}
