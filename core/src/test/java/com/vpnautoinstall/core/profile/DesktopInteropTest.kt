package com.vpnautoinstall.core.profile

import com.vpnautoinstall.core.deploy.ConfigBuilder
import com.vpnautoinstall.core.deploy.XrayBundle
import com.vpnautoinstall.core.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class DesktopInteropTest {
    private val host = "vpn.example"
    private val settings = VpnSettings(
        "vless_reality", port = 8443, profileCount = 2, realityDest = "donor.example",
        realityTransport = RealityTransport.XHTTP, xhttpPath = "/assets", xhttpXmux = true,
    )
    private val stamp = "2024-01-01T00:00:00Z"
    private val naive = """{"host":"203.0.113.1","ssh_port":2222,"ssh_user":"admin","id":"abc",
        "created_at":"$stamp","settings":{"listen_port":443,"protocol":"naiveproxy","domain":"a.example",
        "naive_transport":"quic"},"remote":{"public_ip":"203.0.113.1"},
        "profiles":[{"name":"alice","uri":"naive+quic://alice:pw@a.example:443?padding=true#alice"}]}"""

    @Test fun desktopExportRoundTripsWithoutDisclosingNonClientSecrets() {
        val bundle = ConfigBuilder.build(settings) as XrayBundle
        val remote = RemoteResult(
            settings.protocol, version = "1.2", privateKey = bundle.privateKey, publicKey = bundle.publicKey,
            subscriptionUrl = SecretString("not-for-export"),
        )
        val profiles = ProfileGenerator.buildProfiles(host, settings, bundle, remote)
        val raw = DesktopInterop.exportJson(host, settings, remote, profiles.map {
            it.copy(config = SecretString("ssh-password"))
        }, stamp)
        val json = Json.parseToJsonElement(raw).jsonObject
        assertEquals(setOf("created_at", "host", "settings", "remote", "profiles"), json.keys)
        assertEquals(8443, json.getValue("settings").jsonObject.getValue("listen_port").jsonPrimitive.int)
        for (secret in listOf(bundle.privateKey.reveal(), "private_key", "ssh-password", "not-for-export")) {
            assertFalse(secret in raw)
        }
        val server = DesktopInterop.importDesktopJson(raw).single()
        assertEquals(1704067200000L, server.createdAt)
        assertEquals(settings, server.settings)
        assertEquals(profiles, server.result!!.profiles)
        assertNull(server.result.privateKey)
        assertEquals(remote.publicKey, server.result.publicKey)
        val lines = DesktopInterop.exportTxt(host, settings, profiles).trimEnd().lines()
        assertTrue(lines.first().startsWith("# "))
        assertEquals(profiles.map { it.uri!!.reveal() }, lines.drop(1))
    }

    @Test fun singleAndBothLibraryRootsMapSnakeCaseAndSshOnlyRecords() {
        val expected = DesktopInterop.importDesktopJson(naive).single()
        assertEquals(2222, expected.sshPort)
        assertEquals("admin", expected.sshUser)
        assertEquals("203.0.113.1", expected.result!!.publicIp)
        assertEquals(NaiveTransport.QUIC, expected.settings!!.naiveTransport)
        val list = """[$naive,{"id":"other","host":"ssh.example","profiles":[],"settings":null}]"""
        for (root in listOf(list, """{"records":$list}""")) {
            val servers = DesktopInterop.importDesktopJson(root)
            assertEquals(expected, servers.first())
            assertTrue(servers.last().sshOnly)
        }
    }

    @Test fun rejectsBadUrisAndSanitizesParserFailures() {
        for (bad in listOf(
            naive.replace("naive+quic", "https"),
            naive.replace("naive+quic", "vless"),
            naive.replace("alice:pw", "alice:" + "x".repeat(2953)),
            naive.replace("alice:pw", "alice:я"),
            naive.replace("alice:pw", "alice:%zz"),
            naive.dropLast(2),
            """{"host":"example.org"}""",
        )) {
            val failure = assertThrows(IllegalArgumentException::class.java) { DesktopInterop.importDesktopJson(bad) }
            assertFalse(failure.message.orEmpty().contains("alice"))
            assertNull(failure.cause)
        }
    }

    @Test fun libraryCredentialsStayOutOfPublicExportAndDoNotEstablishSshTrust() {
        val raw = naive.replace("\"ssh_port\":2222", """
            "ssh_password":"desktop-login","host_key_fingerprint":"untrusted",
            "ssh":{"port":2022},"cloud":{"provider":"vultr","instance_id":"vm-id"}
        """.trimIndent())
        val server = DesktopInterop.importDesktopJson("[$raw]").single()
        assertEquals(2022, server.sshPort)
        assertEquals("desktop-login", server.sshPassword?.reveal())
        assertEquals("vm-id", server.cloud?.instanceId)
        assertNull(server.hostKeyFingerprint)
        assertNull(DesktopInterop.importDesktopJson(raw).single().sshPassword)
        val result = server.result!!
        val exported = DesktopInterop.exportJson(server.host, server.settings!!, result, result.profiles, stamp)
        assertFalse("desktop-login" in exported)
    }

    @Test fun mergeDeduplicatesWithinTheBatchAndDoesNotMutateExistingCredentials() {
        val server = DesktopInterop.importDesktopJson(naive).single()
        val existing = server.copy(sshPassword = SecretString("keep"))
        val other = server.copy(id = "new", settings = server.settings!!.copy(port = 8443))
        val merged = DesktopInterop.mergeImportedRecords(
            listOf(existing),
            listOf(server.copy(host = "different.example"), server.copy(id = "new"), other, other.copy(id = "next")),
        )
        assertEquals(listOf(existing, other), merged.merged)
        assertEquals(1, merged.addedCount)
        assertEquals(3, merged.skippedCount)
    }
}
