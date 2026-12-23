package com.vpnautoinstall.app.ui.diagnostics

import com.vpnautoinstall.app.probe.AndroidDirectSocketProvider
import com.vpnautoinstall.app.probe.withoutNetwork
import com.vpnautoinstall.core.model.*
import com.vpnautoinstall.core.probe.VerdictEngine
import org.junit.Assert.*
import org.junit.Test

class ServerLibraryTest {
    private val instance = VultrInstance(
        "i", "test", "ams", "plan", "active", "192.0.2.1", "running", "ok",
        defaultPassword = SecretString("not-for-ui"), ipv6 = "2001:db8::1",
    )
    private val ref = CloudRef("a", instance)

    @Test fun offlineDirectLegSkipsPortsButRetainsSshEvidenceAndLocalRegion() {
        val sockets = AndroidDirectSocketProvider(null)
        assertFalse(sockets.available)
        assertTrue(sockets.resolveAll(instance.mainIp).isEmpty())
        val ssh = ProbeParam("ssh", ProbeState.OK)
        val service = ProbeParam("service", ProbeState.BAD, "inactive")
        val probes = listOf("direct_ip", "vpn_tcp", "tls_sni", "vpn_udp").map {
            ProbeParam(it, ProbeState.BAD, "dns")
        }
        val result = VerdictEngine.synthesize(listOf(ssh, service) + probes).withoutNetwork("ams")
        assertEquals(Headline.DOWN, result.headline)
        assertEquals(listOf(ssh, service), result.params.take(2))
        assertEquals(List(4) { ProbeState.SKIP }, result.params.drop(2).map { it.state })
        assertEquals("NL", result.region?.countryCode)
    }

    @Test fun replacingAnAccountWithAnEmptyListRemovesOnlyItsCloudRows() {
        val snapshot = mapOf("a" to listOf(instance), "b" to listOf(instance.copy(region = "fra")))
        val initial = ServerLibrary.merge(emptyList(), cloudInventory(snapshot))
        assertEquals(listOf("cloud:a:i", "cloud:b:i"), initial.map { it.id })
        val updated = snapshot + ("a" to emptyList<VultrInstance>())
        val remaining = ServerLibrary.merge(emptyList(), cloudInventory(updated)).single()
        assertEquals("cloud:b:i", remaining.id)
        assertEquals("fra", remaining.cloud?.region)
        assertFalse(cloudInventory(updated).toString().contains("not-for-ui"))
    }

    @Test fun remergeUsesOriginalLocalRowsAndDropsStaleCloudState() {
        val local = ServerLibrary.local(ServerRecord(name = "ssh", host = instance.mainIp))
        val snapshot = mapOf("a" to listOf(instance))
        val linked = ServerLibrary.merge(listOf(local), cloudInventory(snapshot)).single()
        assertEquals(true, linked.running)
        val moved = instance.copy(mainIp = "192.0.2.2", powerStatus = "stopped")
        val next = ServerLibrary.merge(listOf(local), cloudInventory(mapOf("a" to listOf(moved))))
        assertEquals(local, next.first())
        assertEquals(false, next.last().running)
        assertTrue(next.last().cloudOnly)
        assertEquals(listOf(local), ServerLibrary.merge(listOf(local), cloudInventory(emptyMap())))
    }

    @Test fun explicitLinkWinsOverRecycledAddressAndRefreshesRegion() {
        val record = ServerRecord(
            name = "saved", host = "192.0.2.2", cloud = ref.cloud.copy(region = "old"),
            settings = VpnSettings("vless_reality", realityTransport = RealityTransport.XHTTP),
        )
        val other = CloudRef("b", instance.copy(mainIp = record.host))
        val rows = ServerLibrary.merge(listOf(ServerLibrary.local(record)), listOf(other, ref, ref))
        assertEquals(2, rows.size)
        assertEquals(record.id, rows.first().id)
        assertEquals("VLESS XHTTP", rows.first().label)
        assertEquals(ref.cloud, rows.first().cloud)
        assertEquals("cloud:b:i", rows.last().id)
        assertTrue(rows.last().cloudOnly)
        assertEquals("Только облако · без профилей", rows.last().label)
        assertFalse(rows.toString().contains("not-for-ui"))
    }

    @Test fun matchesAddressesWithoutLosingLocalIdsOrProfileNames() {
        for (host in listOf(instance.mainIp, "[2001:DB8:0:0:0:0:0:1]")) {
            val record = ServerRecord(
                name = "test", host = host, sshPort = 2222, sshPassword = SecretString("password"),
                result = RemoteResult("hysteria2", listOf(Profile("name", "hysteria2", SecretString("uri")))),
            )
            val row = ServerLibrary.merge(listOf(ServerLibrary.local(record)), listOf(ref)).single()
            assertTrue(row.vultr)
            assertFalse(row.cloudOnly)
            assertTrue(row.hasSsh)
            assertEquals(record.id, row.id)
            assertEquals(listOf("name"), row.profiles)
            assertEquals("Hysteria 2", row.label)
        }
    }

    @Test fun unknownAddressesAndUnrelatedSshEntriesStaySeparate() {
        val pending = CloudRef("a", instance.copy(mainIp = "0.0.0.0", ipv6 = "::"))
        val local = ServerLibrary.local(ServerRecord(name = "ssh", host = "server.example.org"))
        val rows = ServerLibrary.merge(listOf(local), listOf(pending))
        assertEquals(2, rows.size)
        assertFalse(rows.first().vultr)
        assertTrue(rows.last().cloudOnly)
        assertFalse(ServerLibrary.matchesAddress("", ""))
        assertFalse(ServerLibrary.matchesAddress("::", "::"))
        assertFalse(ServerLibrary.matchesAddress("0.0.0.0", "0.0.0.0"))
        assertEquals(listOf(local), ServerLibrary.merge(listOf(local), emptyList()))
    }

    @Test fun oneCardPreservesEveryProtocolRecordAndScopesInstanceIdsByAccount() {
        val records = VpnProtocol.entries.map { kind ->
            ServerLibrary.local(ServerRecord(
                id = kind.id, name = "same", host = instance.mainIp, cloud = ref.cloud, settings = VpnSettings(kind.id),
            ))
        }
        val rows = ServerLibrary.merge(records, listOf(ref, CloudRef("b", instance)))
        val cards = ServerLibrary.cards(rows)
        assertEquals(2, cards.size)
        assertEquals(VpnProtocol.entries.map { it.id }, cards.first().map { it.id })
        assertEquals("cloud:b:i", cards.last().single().id)
    }
}
