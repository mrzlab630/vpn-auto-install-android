package com.vpnautoinstall.core.ssh

import com.vpnautoinstall.core.deploy.ConfigBuilder
import com.vpnautoinstall.core.deploy.NaiveBundle
import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.model.ProxyType
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteOutputTest {
    private val begin = "___HY2_RESULT_BEGIN___"
    private val end = "___HY2_RESULT_END___"

    private fun RemoteOutput.frame(json: String) = apply {
        onLine("$begin\r\n")
        json.lineSequence().forEach(::onLine)
        onLine(end)
    }

    @Test fun resultIsNotLoggedAndPreservesCertificatePin() {
        val log = mutableListOf<String>()
        val receiver = RemoteOutput(VpnProtocol.HYSTERIA2, onLog = log::add)
        receiver.onLine("[STEP 1/6] start")
        val pin = "EF".repeat(32)
        receiver.frame(
            """{"ok":true,"version":"v2.6.1","pin_sha256":"$pin",
               "backup_path":"/etc/hysteria.bak.123","public_ip":"192.0.2.1"}""",
        )
        receiver.onLine("finished")
        assertEquals(listOf("[STEP 1/6] start", "finished"), log)
        val result = receiver.toRemoteResult(0)
        assertEquals("hysteria2", result.protocol)
        assertEquals("v2.6.1", result.version)
        assertEquals(pin, result.pinSha256)
        assertEquals("/etc/hysteria.bak.123", result.backupPath)
        assertEquals("192.0.2.1", result.publicIp)
    }

    @Test fun requiresSuccessfulExitAndExplicitUninstallConfirmation() {
        val check = RemoteOutput().frame("""{"ok":true}""")
        assertFalse(check.toRemoteResult(0).removed)
        assertThrows(InstallError::class.java) { check.toRemoteResult(0, requireRemoved = true) }
        assertThrows(InstallError::class.java) { check.toRemoteResult(1) }
        val removed = RemoteOutput().frame("""{"ok":true,"removed":true}""")
        assertTrue(removed.toRemoteResult(0, requireRemoved = true).removed)
    }

    @Test fun statusUsesBooleansNotTruthyStrings() {
        val status = RemoteOutput().frame(
            """{"ok":true,"active":true,"listening":false,"port_hopping":true,"version":"2.5.0"}""",
        ).toVpnStatus(0)
        assertTrue(status.active)
        assertFalse(status.listening)
        assertTrue(status.portHopping)
        assertEquals("2.5.0", status.version)
        assertThrows(InstallError::class.java) {
            RemoteOutput().frame("""{"ok":true,"active":"true"}""").toVpnStatus(0)
        }
    }

    @Test fun parsesMultilineDetectorWithAllThreeServicesAndRejectsBadPorts() {
        val json = """
            {"ok":true,"services":{
            "hysteria2":{"config_present":true,"unit_present":true,"active":true,
                "listening_ports":["udp:443","tcp:80"],"version":"v2.4.0","port_hopping":true},
            "vless_reality":{"config_present":false,"unit_present":false,"active":false,
                "listening_ports":[],"version":"","port_hopping":false},
            "naiveproxy":{"config_present":true,"unit_present":false,"active":false,
                "listening_ports":[],"version":"v2.9.0","port_hopping":false}
            }}
        """.trimIndent()
        val services = RemoteOutput().frame(json).toDetectionReport(0).services
        assertEquals(3, services.size)
        val hy = services.getValue(VpnProtocol.HYSTERIA2)
        assertTrue(hy.active && hy.portHopping && hy.unitPresent)
        assertEquals(listOf("udp:443", "tcp:80"), hy.listeningPorts)
        assertFalse(services.getValue(VpnProtocol.VLESS_REALITY).configPresent)
        assertEquals("v2.9.0", services.getValue(VpnProtocol.NAIVEPROXY).version)
        for (port in listOf("tcp:65536", "udp:0", "tcp:01", "8080", "other:80")) {
            assertThrows(InstallError::class.java) {
                RemoteOutput().frame(json.replace("udp:443", port)).toDetectionReport(0)
            }
        }
    }

    @Test fun failureFieldsAreRedactedEvenAfterJsonUnescaping() {
        val receiver = RemoteOutput(secrets = listOf("abc", "abc-secret")).frame(
            """{"ok":false,"stage":"verify","message":"Error abc-secret",
                "journal":"abc-secret\nabc\u001b-secret","backup_path":"/etc/abc-secret"}""",
        )
        val error = assertThrows(InstallError::class.java) { receiver.toRemoteResult(1) }
        assertEquals("verify", error.stage)
        assertEquals("Error ••••••", error.message)
        assertEquals("••••••\n••••••", error.journal)
        assertEquals("/etc/••••••", error.backupPath)
        assertFalse("abc-secret" in error.stackTraceToString())
    }

    @Test fun stripsControlsAndRemasksReassembledXrayTokensAndUuids() {
        val log = mutableListOf<String>()
        val receiver = RemoteOutput(VpnProtocol.VLESS_REALITY, listOf("passphrase"), log::add)
        val key = "a".repeat(42) + "_"
        val uuid = "e1938e58-8F72-4b6a-9c72-a6830a8fb13d"
        receiver.onLine("k=${key.take(19)}\u0000${key.drop(19)} id=$uuid")
        receiver.onLine("pass\tphra\u009fse\u007f\u000b")
        assertEquals(listOf("k=•••••• id=••••••", "••••••"), log)
        assertEquals(key, RemoteOutput(VpnProtocol.HYSTERIA2).redact(key))
        assertEquals("x\ny", receiver.redact("\u0000x\n\u001fy\u0080"))
    }

    @Test fun progressMasksCredentialsAndKeyBlocksEvenWithoutAProtocolOrBundle() {
        val log = mutableListOf<String>()
        val receiver = RemoteOutput(secrets = listOf("two\nlines", "e1"), onLog = log::add)
        listOf(
            "two", "lines", "password=not-for-logs", "\"privateKey\": \"untrusted-key\"",
            "e1938e58-8F72-4b6a-9c72-a6830a8fb13d", "-----BEGIN OPENSSH PRIVATE KEY-----",
            "secret-base64", "-----END OPENSSH PRIVATE KEY-----", "done",
        ).forEach(receiver::onLine)
        assertEquals(List(8) { "••••••" } + "done", log)
    }

    @Test fun automaticMaskingIncludesSshProxyAndBothNaiveEncodings() {
        val settings = VpnSettings("naiveproxy", domain = "example.org", acmeEmail = "me@example.org")
        val bundle = ConfigBuilder.build(settings) as NaiveBundle
        val endpoint = ServerRecord(
            name = "test", host = "example.org", sshPassword = SecretString("ssh-password"),
            sshPassphrase = SecretString("key-password"), sshPrivateKey = SecretString("first-line\nkey-line"),
            proxy = ProxyConfig(ProxyType.HTTP, "localhost", 3128, "proxy-user", SecretString("proxy-password")),
        )
        val encoded = bundle.authCredentials.single().reveal()
        val values = listOf(
            "ssh-password", "key-password", "key-line", "proxy-user", "proxy-password",
            Base64.getEncoder().encodeToString("proxy-user:proxy-password".encodeToByteArray()),
            bundle.clients.values.single().reveal(), encoded, Base64.getDecoder().decode(encoded).decodeToString(),
        )
        val log = mutableListOf<String>()
        val receiver = RemoteOutput.forDeployment(endpoint, VpnProtocol.NAIVEPROXY, bundle, log::add)
        values.forEach(receiver::onLine)
        assertEquals(List(values.size) { "••••••" }, log)
    }

    @Test fun malformedMissingDuplicateOrTruncatedFramesDoNotLeakJson() {
        val log = mutableListOf<String>()
        for (lines in listOf(
            listOf(begin, "sensitive-json"), listOf(begin, "sensitive-json", end), listOf(end),
            listOf(begin, begin), listOf(begin, "{}", end, end), listOf(begin, """{"ok":"true"}""", end),
        )) {
            val receiver = RemoteOutput(onLog = log::add)
            val failure = assertThrows(InstallError::class.java) {
                lines.forEach(receiver::onLine)
                receiver.toRemoteResult(0)
            }
            assertFalse("sensitive-json" in failure.stackTraceToString())
        }
        assertTrue(log.isEmpty())
    }
}
