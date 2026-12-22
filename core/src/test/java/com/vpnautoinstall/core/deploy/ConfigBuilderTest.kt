package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.crypto.X25519
import com.vpnautoinstall.core.model.NaiveTransport
import com.vpnautoinstall.core.model.RealityTransport
import com.vpnautoinstall.core.model.StaticPage
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnSettings
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBuilderTest {
    private val cidrs = listOf("127.0.0.0/8", "169.254.0.0/16", "::1/128", "fe80::/10")
    private val hy = VpnSettings(
        "hysteria2", domain = "server.example", acmeEmail = "me@example.org", profileCount = 3, prefix = "user",
    )
    private val xr = hy.copy(protocol = "vless_reality", realityDest = "donor.example", sni = "site.example")
    private val nv = hy.copy(protocol = "naiveproxy")

    private fun InstallBundle.json() = Json.parseToJsonElement(config.reveal()).jsonObject
    private fun JsonObject.child(name: String) = getValue(name).jsonObject
    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonObject.array(name: String) = getValue(name).jsonArray

    private fun InstallBundle.assertMasked(vararg extra: String) {
        for (secret in clients.values.map { it.reveal() } + extra) {
            assertFalse(secret in toString())
            assertFalse(secret in env)
            assertFalse(secret in config.toString())
        }
        assertFalse(config.reveal() in toString())
    }

    @Test fun hysteriaUserpassAndSalamanderAreRandomAndAbsentFromEnv() {
        val settings = hy.copy(obfuscate = true, portHopping = true, port = 4433, reinstall = true)
        val bundle = ConfigBuilder.build(settings) as HysteriaBundle
        val yaml = bundle.config.reveal()
        assertEquals("config.yaml", bundle.configName)
        assertTrue(yaml.startsWith("listen: \":4433\"\nacl:\n  inline:\n"))
        cidrs.forEach { assertTrue("    - reject($it)\n" in yaml) }
        assertTrue("auth:\n  type: userpass\n  userpass:" in yaml)
        assertEquals(listOf("user1", "user2", "user3"), bundle.clients.keys.toList())
        assertEquals(3, bundle.clients.values.distinct().size)
        for ((user, password) in bundle.clients) {
            assertTrue(password.reveal().matches(Regex("[a-zA-Z0-9_-]{24}")))
            assertTrue("    \"$user\": \"${password.reveal()}\"" in yaml)
        }
        val obfs = bundle.obfsPassword!!.reveal()
        assertTrue("salamander:\n    password: \"$obfs\"" in yaml)
        assertTrue("tls:\n  cert: /etc/hysteria/server.crt\n  key: /etc/hysteria/server.key" in yaml)
        assertTrue("masquerade:\n  type: proxy\n  proxy:" in yaml)
        assertFalse("acme:" in yaml)
        assertEquals(
            "TLS_MODE=self_signed\nDOMAIN=server.example\nLISTEN_PORT=4433\n" +
                "PORT_HOPPING=1\nHOP_START=20000\nHOP_END=50000\nREINSTALL=1\n",
            bundle.env,
        )
        assertNotEquals(bundle.clients, ConfigBuilder.build(settings).clients)
        bundle.assertMasked(obfs)
    }

    @Test fun hysteriaAcmeHasOnlyAcmeTlsAndNoUnusedPassword() {
        val bundle = ConfigBuilder.build(hy.copy(tlsMode = TlsMode.ACME)) as HysteriaBundle
        val yaml = bundle.config.reveal()
        assertTrue("acme:\n  domains:\n    - \"server.example\"\n  email: \"me@example.org\"" in yaml)
        assertTrue("TLS_MODE=acme\n" in bundle.env)
        assertFalse("tls:" in yaml)
        assertFalse("obfs:" in yaml)
        assertNull(bundle.obfsPassword)
    }

    @Test fun xrayRealityKeysClientsRoutingAndVision() {
        val bundle = ConfigBuilder.build(xr, ipv6 = true) as XrayBundle
        val config = bundle.json()
        val inbound = config.array("inbounds").single().jsonObject
        assertEquals("::", inbound.text("listen"))
        assertEquals("vless-in", inbound.text("tag"))
        val clients = inbound.child("settings").array("clients")
        assertEquals(3, clients.size)
        assertEquals(3, bundle.clients.values.toSet().size)
        for (client in clients) {
            val obj = client.jsonObject
            assertEquals("xtls-rprx-vision", obj.text("flow"))
            assertEquals(4, UUID.fromString(obj.text("id")).version())
            assertEquals(bundle.clients.getValue(obj.text("email")).reveal(), obj.text("id"))
        }
        val stream = inbound.child("streamSettings")
        assertEquals("tcp", stream.text("network"))
        val reality = stream.child("realitySettings")
        assertEquals("donor.example:443", reality.text("dest"))
        assertEquals("site.example", reality.array("serverNames").single().jsonPrimitive.content)
        assertEquals(bundle.privateKey.reveal(), reality.text("privateKey"))
        assertEquals(bundle.shortId.reveal(), reality.array("shortIds").single().jsonPrimitive.content)
        assertTrue(bundle.shortId.reveal().matches(Regex("[0-9a-f]{16}")))
        val decoder = Base64.getUrlDecoder()
        assertArrayEquals(X25519.publicKey(decoder.decode(bundle.privateKey.reveal())), decoder.decode(bundle.publicKey))
        val rule = config.child("routing").array("rules").single().jsonObject
        assertEquals("block", rule.text("outboundTag"))
        assertEquals(cidrs, rule.array("ip").map { it.jsonPrimitive.content })
        assertEquals(
            "LISTEN_PORT=443\nREALITY_DEST=donor.example\nREALITY_DEST_PORT=443\nREALITY_SNI=site.example\nREINSTALL=0\n",
            bundle.env,
        )
        bundle.assertMasked(bundle.privateKey.reveal(), bundle.shortId.reveal())
    }

    @Test fun xhttpDoesNotEnableVision() {
        val settings = xr.copy(realityTransport = RealityTransport.XHTTP, xhttpPath = "/assets")
        val inbound = ConfigBuilder.build(settings).json().array("inbounds").single().jsonObject
        assertEquals("0.0.0.0", inbound.text("listen"))
        val stream = inbound.child("streamSettings")
        assertEquals("xhttp", stream.text("network"))
        assertEquals("/assets", stream.child("xhttpSettings").text("path"))
        assertTrue(inbound.child("settings").array("clients").none { "flow" in it.jsonObject })
    }

    @Test fun naiveCaddyHasDoubleBase64CredentialsProbeResistanceAndTwoIssuers() {
        val bundle = ConfigBuilder.build(nv) as NaiveBundle
        val apps = bundle.json().child("apps")
        val server = apps.child("http").child("servers").child("srv0")
        assertEquals(listOf("h1", "h2"), server.array("protocols").map { it.jsonPrimitive.content })
        val routes = server.array("routes")
        val handler = routes[0].jsonObject.array("handle").single().jsonObject
        assertEquals("forward_proxy", handler.text("handler"))
        assertTrue(handler.child("probe_resistance").isEmpty())
        assertEquals("true", handler.text("hide_ip"))
        assertEquals("true", handler.text("hide_via"))
        val tokens = handler.array("auth_credentials").map { it.jsonPrimitive.content }
        val decoder = Base64.getDecoder()
        assertEquals(
            bundle.clients.map { (name, value) -> "$name:${value.reveal()}" },
            tokens.map { decoder.decode(decoder.decode(it)).decodeToString() },
        )
        val site = routes[1].jsonObject.array("handle").single().jsonObject
        assertEquals("file_server", site.text("handler"))
        assertEquals("/var/www/naiveproxy", site.text("root"))
        val policy = apps.child("tls").child("automation").array("policies").single().jsonObject
        val issuers = policy.array("issuers")
        assertEquals(2, issuers.size)
        assertTrue("letsencrypt.org" in issuers[0].jsonObject.text("ca"))
        assertTrue("zerossl.com" in issuers[1].jsonObject.text("ca"))
        assertEquals(
            "LISTEN_PORT=443\nDOMAIN=server.example\nTRANSPORT=https\nCAMOUFLAGE=static\nREINSTALL=0\n", bundle.env,
        )
        bundle.assertMasked(*tokens.toTypedArray())
    }

    @Test fun fiveDifferentPagesEscapeReservedWordsAndMarkup() {
        val pages = StaticPage.entries.map {
            ConfigBuilder.build(nv.copy(domain = "NaiveProxy-VPN.example", staticPage = it)).indexHtml!!
        }
        assertEquals(5, pages.toSet().size)
        pages.forEach {
            assertTrue(it.startsWith("<!doctype html>"))
            assertTrue("&#78;" in it)
            assertFalse(Regex("vpn|naive|proxy", RegexOption.IGNORE_CASE).containsMatchIn(it))
        }
        assertTrue("&lt;b&gt;&amp;" in ConfigBuilder.staticHtml(StaticPage.STUDIO, "<b>&"))
    }

    @Test fun quicReverseProxyHasTlsUpstreamButNoUploadedPage() {
        val settings = nv.copy(naiveTransport = NaiveTransport.QUIC, reverseProxy = "https://up.example:8443")
        val bundle = ConfigBuilder.build(settings) as NaiveBundle
        assertNull(bundle.indexHtml)
        assertTrue("TRANSPORT=quic\nCAMOUFLAGE=reverse_proxy\n" in bundle.env)
        val server = bundle.json().child("apps").child("http").child("servers").child("srv0")
        assertEquals("h3", server.array("protocols").last().jsonPrimitive.content)
        val site = server.array("routes").last().jsonObject.array("handle").single().jsonObject
        assertEquals("reverse_proxy", site.text("handler"))
        assertEquals("up.example:8443", site.array("upstreams").single().jsonObject.text("dial"))
        assertEquals("up.example", site.child("transport").child("tls").text("server_name"))
    }
}
