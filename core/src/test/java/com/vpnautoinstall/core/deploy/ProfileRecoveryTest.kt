package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.model.*
import com.vpnautoinstall.core.profile.DesktopInterop
import com.vpnautoinstall.core.profile.ProfileGenerator
import com.vpnautoinstall.core.ssh.InstallError
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ProfileRecoveryTest {
    private val host = "192.0.2.1"
    private val hy = "/etc/hysteria/config.yaml"
    private val xray = "/usr/local/etc/xray/config.json"
    private val naive = "/etc/naiveproxy/config.json"
    private fun parse(vararg files: Pair<String, String>) =
        ProfileRecovery.parseFiles(host, files.associate { it.first to it.second.encodeToByteArray() })

    @Test fun roundTripsAllProtocolsAndNeverReturnsRealityPrivateKey() {
        for (transport in RealityTransport.entries) {
            val settings = listOf(
                VpnSettings("hysteria2", port = 8443, profileCount = 12, domain = "hy.example.org",
                    tlsMode = TlsMode.ACME, acmeEmail = "me@example.org", obfuscate = true),
                VpnSettings("vless_reality", port = 443, profileCount = 3, realityDest = "example.org",
                    realityDestPort = 9443, sni = "www.example.org", realityTransport = transport, xhttpPath = "/edge"),
                VpnSettings("naiveproxy", port = 443, profileCount = 2, domain = "naive.example.org",
                    acmeEmail = "me@example.org", naiveTransport = NaiveTransport.QUIC, reverseProxy = "https://example.org:8443"),
            )
            val bundles = settings.map { ConfigBuilder.build(it, ipv6 = true) }
            val files = listOf(hy, xray, naive).zip(bundles.map { it.config.reveal() })
            val recovered = parse(*files.toTypedArray())
            assertEquals(3, recovered.size)
            val reality = bundles[1] as XrayBundle
            assertEquals(reality.publicKey, recovered[1].result.publicKey)
            assertTrue(recovered[1].ipv6)
            assertEquals("https://example.org:8443", recovered[2].settings.reverseProxy)
            recovered.forEachIndexed { index, item ->
                val expected = ProfileGenerator.buildProfiles(host, settings[index], bundles[index], item.result)
                assertEquals(expected, item.profiles)
                assertNull(item.result.privateKey)
                assertFalse(item.toString().contains(reality.privateKey.reveal()))
                item.profiles.forEach { assertFalse(DesktopInterop.clientUri(it).contains(reality.privateKey.reveal())) }
            }
        }
    }

    @Test fun selfSignedDnsSanPinPortHoppingAndQuotedYaml() {
        val config = """
            listen: ":8443"
            auth:
              type: userpass
              userpass:
                "user:one": "a\"b"
                'user''two': 'x:y'
            masquerade:
              proxy:
                url: https://example.org/
        """.trimIndent()
        val cert = """
            -----BEGIN CERTIFICATE-----
            MIIBhDCCASmgAwIBAgIUN57tCTT7ZaIvtLtWdxpplarL6MowCgYIKoZIzj0EAwIw
            GTEXMBUGA1UEAwwOY24uZXhhbXBsZS5vcmcwHhcNMjYxMjIzMDg1NDI1WhcNMjcx
            MjIzMDg1NDI1WjAZMRcwFQYDVQQDDA5jbi5leGFtcGxlLm9yZzBZMBMGByqGSM49
            AgEGCCqGSM49AwEHA0IABDiWA39Y9RPKcQrO6kF4jH7UVqwAt8CHSUtc6+ZEyYwb
            9eym/iLaZmgugnBpqCr4kbc0E1jBQL0DD14YTxO8uGyjTzBNMB0GA1UdDgQWBBQh
            7MVgLjGT728U4kfSpl0DX463jjAPBgNVHRMBAf8EBTADAQH/MBsGA1UdEQQUMBKC
            EGVkZ2UuZXhhbXBsZS5vcmcwCgYIKoZIzj0EAwIDSQAwRgIhAJlqHu8/YSL5ErZL
            HbX+mkGEr96rZOAe5HKpGRjta10gAiEApdXhCJqZe0ToFCa00iEUwVxPzRsMm+v0
            2GrqSb/E0yk=
            -----END CERTIFICATE-----
        """.trimIndent()
        val item = parse(
            hy to config, "/etc/hysteria/server.crt" to cert,
            "/etc/systemd/system/hysteria-porthopping.service" to "ExecStart=iptables --dport 21000:31000",
        ).single()
        assertEquals("edge.example.org", item.settings.domain)
        assertEquals("82CD90F0D85F9B60197ED9EDC9233A47D2A32342A37CE095827735A90BB988BF", item.result.pinSha256)
        assertEquals(listOf("user:one", "user'two"), item.profiles.map { it.name })
        val uri = DesktopInterop.clientUri(item.profiles.first())
        assertTrue(uri.startsWith("hysteria2://user%3Aone:a%22b@$host:8443/"))
        assertTrue(uri.contains("pinSHA256=${item.result.pinSha256}"))
        assertTrue(uri.contains("mport=21000-31000"))
        assertThrows(InstallError::class.java) { parse(hy to config) }
    }

    @Test fun xhttpFallbackNamesAndXmux() {
        val bundle = ConfigBuilder.build(VpnSettings("vless_reality", realityDest = "example.org",
            realityTransport = RealityTransport.XHTTP, profileCount = 3))
        val modified = bundle.config.reveal().replace("\"client2\"", "\"client1\"").replace("\"client3\"", "\"\"")
            .replace("\"path\":\"/\"", """"path":"/path","mode":"stream-up","extra":{"xmux":{}}""")
        val item = parse(xray to modified).single()
        assertEquals(listOf("client1", "client2", "client3"), item.profiles.map { it.name })
        assertTrue(item.settings.xhttpXmux)
        assertTrue(DesktopInterop.clientUri(item.profiles.first()).contains("path=%2Fpath&mode=stream-up"))
    }

    @Test fun naiveHttpsSkipsAcmeListenerAndSplitsOnce() {
        fun encode(value: String) = Base64.getEncoder().encodeToString(value.encodeToByteArray())
        val bundle = ConfigBuilder.build(VpnSettings("naiveproxy", domain = "example.org",
            acmeEmail = "me@example.org")) as NaiveBundle
        val config = bundle.config.reveal().replace("\":443\"", "\":80\",\":443\"")
            .replace(bundle.authCredentials.single().reveal(), encode(encode("first:p:a")))
        val item = parse(naive to config).single()
        assertEquals("", item.settings.reverseProxy)
        assertTrue(DesktopInterop.clientUri(item.profiles.single()).startsWith("naive+https://first:p%3Aa@example.org:443"))
        val auto = config.substringBefore("\"tls\":") +
            """"tls":{"certificates":{"automate":[{"domain":"example.org"}]}}}}"""
        val legacy = parse(naive to auto).single()
        assertEquals(item.profiles, legacy.profiles)
        assertTrue(legacy.settings.acmeEmail.isEmpty())
        assertThrows(InstallError::class.java) { parse(naive to config.replace(encode(encode("first:p:a")), encode(encode("x:\n")))) }
    }

    @Test fun invalidScalarAndOversizedClientSetFailClosed() {
        val bundle = ConfigBuilder.build(VpnSettings("vless_reality", realityDest = "example.org")) as XrayBundle
        val malformed = bundle.config.reveal().replace(bundle.privateKey.reveal(), "secret-invalid")
        val error = assertThrows(InstallError::class.java) { parse(xray to malformed) }
        assertFalse(error.message.contains("secret-invalid"))
        assertNull(error.cause)
        val config = ConfigBuilder.build(VpnSettings("hysteria2", domain = "example.org",
            acmeEmail = "me@example.org", tlsMode = TlsMode.ACME, profileCount = 100)).config.reveal()
            .replace("domains:\n    - \"example.org\"", "domains: ['example.org']")
        assertEquals(100, parse(hy to config).single().profiles.size)
        val tooMany = config.replace("masquerade:", "    extra: password\nmasquerade:")
        assertThrows(InstallError::class.java) { parse(hy to tooMany) }
    }

    @Test fun rejectsMalformedDuplicateAndOversizedInputWithoutEcho() {
        assertEquals("На VPS не найдены конфигурации VPN AutoInstall.",
            assertThrows(InstallError::class.java) { parse() }.message)
        val marker = "sensitive-marker"
        for (path in listOf(hy, xray, naive)) {
            val error = assertThrows(InstallError::class.java) { parse(path to """{"privateKey":"$marker"""") }
            assertEquals("recover", error.stage)
            assertFalse(error.toString().contains(marker))
            assertNull(error.cause)
        }
        val files = mutableMapOf<String, ByteArray>()
        fun collect(line: String) = ProfileRecovery.collectLine(line, files)
        collect("/etc/shadow\t$marker")
        assertTrue(files.isEmpty())
        assertThrows(InstallError::class.java) { collect("$hy\t$marker") }
        val oversized = Base64.getEncoder().encodeToString(ByteArray(Ssh.RECOVERY_FILE_CAP_BYTES + 1))
        assertThrows(InstallError::class.java) { collect("$hy\t$oversized") }
        collect("$hy\tYQ==")
        assertThrows(InstallError::class.java) { collect("$hy\tYQ==") }
        assertEquals("a", files.getValue(hy).decodeToString())
    }
}
