package com.vpnautoinstall.core.profile

import com.vpnautoinstall.core.deploy.ConfigBuilder
import com.vpnautoinstall.core.deploy.HysteriaBundle
import com.vpnautoinstall.core.deploy.XrayBundle
import com.vpnautoinstall.core.model.*
import java.net.URLDecoder
import org.junit.Assert.*
import org.junit.Test

class ProfileGeneratorTest {
    private val pin = "A0".repeat(32)
    private val hy = VpnSettings("hysteria2", domain = "vpn.example", acmeEmail = "me@example.org")
    private val xr = hy.copy(protocol = "vless_reality", realityDest = "donor.example")
    private val host = "2001:db8::1"
    private val remote = RemoteResult(hy.protocol, pinSha256 = pin)

    @Test fun selfSignedHysteriaEncodesComponentsAndKeepsQueryOrder() {
        val settings = hy.copy(obfuscate = true, portHopping = true, port = 8443)
        val bundle = HysteriaBundle("", SecretString(""), mapOf("a b" to SecretString("~+!*:/")), SecretString("я&=%"))
        val profile = ProfileGenerator.buildProfiles(host, settings, bundle, remote).single()
        assertEquals(
            "hysteria2://a%20b:~%2B%21%2A%3A%2F@[2001:db8::1]:8443/?sni=vpn.example&insecure=1" +
                "&pinSHA256=$pin&obfs=salamander&obfs-password=%D1%8F%26%3D%25&mport=20000-50000#a%20b",
            profile.uri!!.reveal(),
        )
        assertFalse("pinSHA256" in profile.toString())
    }

    @Test fun selfSignedRequiresAnUppercaseSha256Fingerprint() {
        val bundle = ConfigBuilder.build(hy)
        for (invalid in listOf("", "F".repeat(63), pin.lowercase(), "G".repeat(64))) {
            assertThrows(IllegalArgumentException::class.java) {
                ProfileGenerator.buildProfiles(host, hy, bundle, remote.copy(pinSha256 = invalid))
            }
        }
    }

    @Test fun acmeGeneratesOneHundredStableProfilesInNumericOrder() {
        val settings = hy.copy(profileCount = 100, tlsMode = TlsMode.ACME)
        val bundle = ConfigBuilder.build(settings)
        val profiles = ProfileGenerator.buildProfiles(host, settings, bundle, remote)
        assertEquals((1..100).map { "client$it" }, profiles.map { it.name })
        assertEquals(profiles, ProfileGenerator.buildProfiles(host, settings, bundle, remote))
        profiles.forEach {
            assertEquals(
                "hysteria2://${it.name}:${bundle.clients.getValue(it.name).reveal()}" +
                    "@vpn.example:443/?sni=vpn.example#${it.name}",
                DesktopInterop.clientUri(it),
            )
        }
        for (count in listOf(0, 101, 2)) {
            assertThrows(IllegalArgumentException::class.java) {
                ProfileGenerator.buildProfiles(host, settings.copy(profileCount = count), bundle, remote)
            }
        }
    }

    @Test fun realityTcpHasVisionAndOnlyPublicMaterial() {
        val bundle = ConfigBuilder.build(xr) as XrayBundle
        val uri = ProfileGenerator.buildProfiles("[$host]", xr, bundle, RemoteResult(xr.protocol)).single().uri!!.reveal()
        assertEquals(
            "vless://${bundle.clients.values.single().reveal()}@[$host]:443?encryption=none&flow=xtls-rprx-vision" +
                "&security=reality&sni=donor.example&fp=chrome&pbk=${bundle.publicKey}" +
                "&sid=${bundle.shortId.reveal()}&type=tcp#client1",
            uri,
        )
        assertFalse(bundle.privateKey.reveal() in uri)
    }

    @Test fun xhttpHasCompactEscapedExtraWithOptionalXmuxAndNoFlow() {
        for (xmux in listOf(false, true)) {
            val settings = xr.copy(
                realityTransport = RealityTransport.XHTTP, sni = "sni.example", realityFingerprint = "firefox",
                xhttpPath = "/a+b", xhttpMode = "stream-up", xhttpXmux = xmux,
            )
            val uri = ProfileGenerator.buildProfiles(
                host, settings, ConfigBuilder.build(settings), RemoteResult(xr.protocol),
            ).single().uri!!.reveal()
            assertFalse("flow=" in uri)
            assertTrue("&sni=sni.example&fp=firefox&" in uri)
            assertTrue("&type=xhttp&path=%2Fa%2Bb&mode=stream-up&extra=%7B" in uri)
            val extra = URLDecoder.decode(uri.substringAfter("extra=").substringBefore('#'), "UTF-8")
            val mux = if (xmux) ""","xmux":{"maxConcurrency":"16-32","hMaxRequestTimes":"600-900","hMaxReusableSecs":"1800-3000"}""" else ""
            assertEquals("""{"xPaddingBytes":"100-1000"$mux}""", extra)
        }
    }

    @Test fun naiveUsesDomainAndTransport() {
        for (transport in NaiveTransport.entries) {
            val settings = hy.copy(protocol = "naiveproxy", naiveTransport = transport)
            val bundle = ConfigBuilder.build(settings)
            assertEquals(
                "naive+${transport.name.lowercase()}://client1:${bundle.clients.values.single().reveal()}" +
                    "@vpn.example:443?padding=true#client1",
                ProfileGenerator.buildProfiles(host, settings, bundle, RemoteResult(settings.protocol)).single().uri!!.reveal(),
            )
        }
    }

    @Test fun qrByteLimitIsPrintableAsciiOnly() {
        assertTrue(ProfileGenerator.fitsQr(" ~" + "a".repeat(2951)))
        for (bad in listOf("a".repeat(2954), "я", "\n", "\u007f")) assertFalse(ProfileGenerator.fitsQr(bad))
        val settings = xr.copy(realityTransport = RealityTransport.XHTTP, xhttpPath = "/".repeat(1000))
        assertThrows(IllegalArgumentException::class.java) {
            ProfileGenerator.buildProfiles(host, settings, ConfigBuilder.build(settings), RemoteResult(xr.protocol))
        }
    }
}
