package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.model.NaiveTransport
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeployPlannerTest {
    private val scripts = ScriptAssembler(assetScripts)
    private val planner = DeployPlanner(scripts)
    private val server = ServerRecord(name = "test", host = "2001:db8::1")
    private val hy = VpnSettings("hysteria2", domain = "example.org")
    private val xr = VpnSettings("vless_reality", realityDest = "donor.example", realityDestPort = 8443)
    private val nv = VpnSettings("naiveproxy", domain = "example.org", acmeEmail = "test@example.org")

    @Test fun rootUsesStagedFileAndSudoUsesOnlyTrustedStdinForCode() {
        val dir = "/tmp/hy2-autoinstall-" + "0a".repeat(16)
        for (settings in listOf(hy, xr, nv)) {
            val plan = planner.planInstall(server.copy(settings = settings))
            val protocol = VpnProtocol.fromId(settings.protocol)
            assertTrue(plan.isInstall)
            assertEquals(protocol, plan.bundle!!.protocol)
            assertEquals("bash $dir/${protocol.installer}", plan.command(true, dir))
            assertTrue(plan.stdinBytes(true).isEmpty())
            assertEquals("bash -s -- --install $dir", plan.command(false, dir))
            assertArrayEquals(scripts.assembleInstaller(protocol), plan.stdinBytes(false))
            assertThrows(IllegalArgumentException::class.java) { plan.command(true, "$dir; bad") }
            assertThrows(IllegalArgumentException::class.java) { plan.command(false, "/tmp/other") }
            if (settings == xr) {
                assertEquals("donor.example", plan.donor!!.host)
                assertEquals("donor.example", plan.donor.sni)
                assertEquals(8443, plan.donor.port)
                assertTrue("\"listen\":\"::\"" in plan.bundle.config.reveal())
            } else assertNull(plan.donor)
        }
    }

    @Test fun checkStatusAndUninstallNeverUploadOrRunDonorPreflight() {
        VpnProtocol.entries.forEach { protocol ->
            val check = planner.planCheck(protocol)
            val uninstall = planner.planUninstall(protocol)
            assertEquals("bash -s -- --check", check.command(true))
            assertEquals("bash -s -- --uninstall", uninstall.command(false))
            for (plan in listOf(check, uninstall)) {
                assertFalse(plan.isInstall)
                assertNull(plan.bundle)
                assertNull(plan.donor)
                assertNull(plan.maxBytes)
                assertArrayEquals(scripts.assembleInstaller(protocol), plan.stdinBytes(true))
            }
        }
        assertEquals("bash -s -- --status", planner.planStatus(hy).command(false))
        assertEquals("bash -s -- --status 1234", planner.planStatus(xr.copy(port = 1234)).command(false))
        assertEquals("bash -s -- --status 443 https", planner.planStatus(nv).command(true))
        val quic = planner.planStatus(nv.copy(port = 8443, naiveTransport = NaiveTransport.QUIC))
        assertEquals("bash -s -- --status 8443 quic", quic.command(false))
    }

    @Test fun detectIsBoundedAndIndependentOfVpnSettings() {
        val plan = planner.planDetect()
        assertEquals(4096, plan.maxBytes)
        assertNull(plan.bundle)
        assertNull(plan.protocol)
        assertEquals("bash -s -- --detect", plan.command(false))
        assertArrayEquals(scripts.assembleDetector(), plan.stdinBytes(true))
    }

    @Test fun rejectsBadServerAddressesAndPorts() {
        for (bad in listOf("", " ", "host:22", "1.2.3.999", "host\nx", "-flags", "user@example.org", "[abc]")) {
            assertThrows(IllegalArgumentException::class.java) { planner.planInstall(server.copy(host = bad), hy) }
        }
        for (port in listOf(-1, 0, 65536)) {
            assertThrows(IllegalArgumentException::class.java) { planner.planInstall(server.copy(sshPort = port), hy) }
            assertThrows(IllegalArgumentException::class.java) { planner.planStatus(xr.copy(port = port)) }
        }
        for (host in listOf("localhost", "server.example", "192.0.2.1", "::1")) SettingsValidator.host(host)
    }

    @Test fun validatesEveryFieldUsedByRemoteEnvAndCommands() {
        val invalid = listOf(
            hy.copy(domain = "bad..example"), hy.copy(domain = "-bad.example"), hy.copy(domain = "example.42"),
            hy.copy(domain = "name\nREINSTALL=1"), hy.copy(domain = "a".repeat(64) + ".example"),
            hy.copy(profileCount = 0), hy.copy(profileCount = 101), hy.copy(prefix = "two words"),
            hy.copy(prefix = "bad:"), hy.copy(hopStart = 0), hy.copy(hopStart = hy.hopEnd),
            hy.copy(hopEnd = hy.hopStart - 1), hy.copy(hopEnd = 65536), hy.copy(tlsMode = TlsMode.ACME),
            hy.copy(masqueradeUrl = "file:///etc/hosts"), xr.copy(realityDest = "127.0.0.1"),
            xr.copy(sni = "site;bad"), xr.copy(realityDestPort = 0), nv.copy(port = 80),
            nv.copy(acmeEmail = "wrong"), nv.copy(acmeEmail = "user@localhost"), nv.copy(acmeEmail = "a@b@c.net"),
            nv.copy(reverseProxy = "https://user:pass@bad.example"), nv.copy(reverseProxy = "http://bad.example/x"),
        )
        invalid.forEach { settings ->
            assertThrows(IllegalArgumentException::class.java) { planner.planInstall(server, settings) }
        }
        assertThrows(IllegalArgumentException::class.java) { planner.planStatus(nv.copy(port = 80)) }
        SettingsValidator.validate(hy.copy(profileCount = 100, hopStart = 1, hopEnd = 65535))
        SettingsValidator.validate(nv.copy(port = 65535))
    }
}
