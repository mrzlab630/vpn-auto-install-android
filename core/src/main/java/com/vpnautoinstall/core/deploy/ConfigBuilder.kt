package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.config.CoreConfig.Profile
import com.vpnautoinstall.core.crypto.X25519
import com.vpnautoinstall.core.model.NaiveTransport
import com.vpnautoinstall.core.model.RealityTransport
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.StaticPage
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import com.vpnautoinstall.core.util.HostPort
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
sealed class InstallBundle {
    abstract val protocol: VpnProtocol
    abstract val env: String
    abstract val config: SecretString
    abstract val clients: Map<String, SecretString>
    open val indexHtml: String? get() = null
    val configName get() = if (protocol == VpnProtocol.HYSTERIA2) "config.yaml" else "config.json"
    final override fun toString() = "InstallBundle(protocol=$protocol, clients=${clients.size}, config=••••••)"
}

@Serializable
class HysteriaBundle internal constructor(
    override val env: String,
    override val config: SecretString,
    override val clients: Map<String, SecretString>,
    val obfsPassword: SecretString?,
) : InstallBundle() {
    override val protocol get() = VpnProtocol.HYSTERIA2
}

@Serializable
class XrayBundle internal constructor(
    override val env: String,
    override val config: SecretString,
    override val clients: Map<String, SecretString>,
    val privateKey: SecretString,
    val publicKey: String,
    val shortId: SecretString,
) : InstallBundle() {
    override val protocol get() = VpnProtocol.VLESS_REALITY
}

@Serializable
class NaiveBundle internal constructor(
    override val env: String,
    override val config: SecretString,
    override val clients: Map<String, SecretString>,
    override val indexHtml: String?,
    val authCredentials: List<SecretString>,
) : InstallBundle() {
    override val protocol get() = VpnProtocol.NAIVEPROXY
}

object ConfigBuilder {
    private val random = SecureRandom()
    private val url64 = Base64.getUrlEncoder().withoutPadding()
    private val base64 = Base64.getEncoder()
    private val blocked = listOf("127.0.0.0/8", "169.254.0.0/16", "::1/128", "fe80::/10")

    fun build(settings: VpnSettings, ipv6: Boolean = false): InstallBundle {
        SettingsValidator.validate(settings)
        val protocol = VpnProtocol.fromId(settings.protocol)
        val clients = (Profile.MIN_PROFILES..settings.profileCount).associate { n ->
            val credential = if (protocol == VpnProtocol.VLESS_REALITY) {
                SecretString(UUID.randomUUID().toString())
            } else password()
            "${settings.prefix}$n" to credential
        }
        return when (protocol) {
            VpnProtocol.HYSTERIA2 -> hysteria(settings, clients)
            VpnProtocol.VLESS_REALITY -> xray(settings, clients, ipv6)
            VpnProtocol.NAIVEPROXY -> naive(settings, clients)
        }
    }

    private fun password() = SecretString(url64.encodeToString(ByteArray(18).also(random::nextBytes)))
    private fun Boolean.flag() = if (this) 1 else 0

    private fun hysteria(s: VpnSettings, clients: Map<String, SecretString>): HysteriaBundle {
        val obfsPassword = if (s.obfuscate) password() else null
        val env = """
            TLS_MODE=${s.tlsMode.name.lowercase()}
            DOMAIN=${s.domain}
            LISTEN_PORT=${s.listenPort}
            PORT_HOPPING=${s.portHopping.flag()}
            HOP_START=${s.hopStart}
            HOP_END=${s.hopEnd}
            REINSTALL=${s.reinstall.flag()}
        """.trimIndent() + "\n"
        // JSON string literals are also YAML double-quoted scalars (including numeric-looking passwords).
        val yaml = buildString {
            appendLine("listen: \":${s.listenPort}\"")
            appendLine("acl:")
            appendLine("  inline:")
            blocked.forEach { appendLine("    - reject($it)") }
            appendLine("auth:")
            appendLine("  type: userpass")
            appendLine("  userpass:")
            clients.forEach { (name, value) -> appendLine("    \"$name\": \"${value.reveal()}\"") }
            appendLine("masquerade:")
            appendLine("  type: proxy")
            appendLine("  proxy:")
            appendLine("    url: ${JsonPrimitive(s.masqueradeUrl)}")
            appendLine("    rewriteHost: true")
            if (s.tlsMode == TlsMode.ACME) {
                appendLine("acme:")
                appendLine("  domains:")
                appendLine("    - \"${s.domain}\"")
                appendLine("  email: \"${s.acmeEmail}\"")
            } else {
                appendLine("tls:")
                appendLine("  cert: /etc/hysteria/server.crt")
                appendLine("  key: /etc/hysteria/server.key")
            }
            if (obfsPassword != null) {
                appendLine("obfs:")
                appendLine("  type: salamander")
                appendLine("  salamander:")
                appendLine("    password: \"${obfsPassword.reveal()}\"")
            }
        }
        return HysteriaBundle(env, SecretString(yaml), clients, obfsPassword)
    }

    private fun xray(s: VpnSettings, clients: Map<String, SecretString>, ipv6: Boolean): XrayBundle {
        val keys = X25519.generateKeyPair()
        val privateKey = try {
            SecretString(url64.encodeToString(keys.privateKey))
        } finally {
            keys.privateKey.fill(0)
        }
        val publicKey = url64.encodeToString(keys.publicKey)
        val shortId = SecretString(ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) })
        val xhttp = s.realityTransport == RealityTransport.XHTTP
        val env = """
            LISTEN_PORT=${s.listenPort}
            REALITY_DEST=${s.realityDest}
            REALITY_DEST_PORT=${s.realityDestPort}
            REALITY_SNI=${s.realitySni}
            REINSTALL=${s.reinstall.flag()}
        """.trimIndent() + "\n"
        val json = buildJsonObject {
            putJsonObject("log") { put("loglevel", "warning") }
            putJsonArray("inbounds") {
                addJsonObject {
                    put("tag", "vless-in")
                    put("listen", if (ipv6) "::" else "0.0.0.0")
                    put("port", s.listenPort)
                    put("protocol", "vless")
                    putJsonObject("settings") {
                        put("decryption", "none")
                        putJsonArray("clients") {
                            clients.forEach { (name, id) ->
                                addJsonObject {
                                    put("id", id.reveal())
                                    put("email", name)
                                    if (!xhttp) put("flow", "xtls-rprx-vision")
                                }
                            }
                        }
                    }
                    putJsonObject("streamSettings") {
                        put("network", if (xhttp) "xhttp" else "tcp")
                        put("security", "reality")
                        putJsonObject("realitySettings") {
                            put("show", false)
                            put("dest", HostPort.format(s.realityDest, s.realityDestPort))
                            put("xver", 0)
                            putJsonArray("serverNames") { add(s.realitySni) }
                            put("privateKey", privateKey.reveal())
                            putJsonArray("shortIds") { add(shortId.reveal()) }
                        }
                        if (xhttp) putJsonObject("xhttpSettings") { put("path", s.xhttpPath) }
                    }
                }
            }
            putJsonArray("outbounds") {
                addJsonObject { put("tag", "direct"); put("protocol", "freedom") }
                addJsonObject { put("tag", "block"); put("protocol", "blackhole") }
            }
            putJsonObject("routing") {
                put("domainStrategy", "IPIfNonMatch")
                putJsonArray("rules") {
                    addJsonObject {
                        put("type", "field")
                        put("ip", JsonArray(blocked.map(::JsonPrimitive)))
                        put("outboundTag", "block")
                    }
                }
            }
        }
        return XrayBundle(env, SecretString("$json\n"), clients, privateKey, publicKey, shortId)
    }

    private fun naive(s: VpnSettings, clients: Map<String, SecretString>): NaiveBundle {
        val static = s.reverseProxy.isEmpty()
        val env = """
            LISTEN_PORT=${s.listenPort}
            DOMAIN=${s.domain}
            TRANSPORT=${s.naiveTransport.name.lowercase()}
            CAMOUFLAGE=${if (static) "static" else "reverse_proxy"}
            REINSTALL=${s.reinstall.flag()}
        """.trimIndent() + "\n"
        // The plugin compares Basic tokens, and Go serializes its [][]byte as base64 strings.
        val credentials = clients.map { (name, password) ->
            val token = base64.encode("$name:${password.reveal()}".encodeToByteArray())
            SecretString(base64.encodeToString(token))
        }
        val server = buildJsonObject {
            putJsonArray("listen") { add(":${s.listenPort}") }
            putJsonArray("protocols") {
                add("h1")
                add("h2")
                if (s.naiveTransport == NaiveTransport.QUIC) add("h3")
            }
            putJsonArray("tls_connection_policies") { addJsonObject {} }
            putJsonArray("routes") {
                addJsonObject {
                    putJsonArray("handle") {
                        addJsonObject {
                            put("handler", "forward_proxy")
                            putJsonArray("auth_credentials") { credentials.forEach { add(it.reveal()) } }
                            put("hide_ip", true)
                            put("hide_via", true)
                            putJsonObject("probe_resistance") {}
                        }
                    }
                }
                addJsonObject {
                    putJsonArray("match") { addJsonObject { putJsonArray("host") { add(s.domain) } } }
                    putJsonArray("handle") { add(siteHandler(s.reverseProxy)) }
                }
            }
        }
        val json = buildJsonObject {
            putJsonObject("admin") { put("disabled", true) }
            putJsonObject("apps") {
                putJsonObject("http") {
                    putJsonObject("servers") { put("srv0", server) }
                }
                putJsonObject("tls") {
                    putJsonObject("automation") {
                        putJsonArray("policies") {
                            addJsonObject {
                                putJsonArray("subjects") { add(s.domain) }
                                putJsonArray("issuers") {
                                    for (ca in listOf(
                                        "https://acme-v02.api.letsencrypt.org/directory",
                                        "https://acme.zerossl.com/v2/DV90",
                                    )) {
                                        addJsonObject {
                                            put("module", "acme")
                                            put("ca", ca)
                                            put("email", s.acmeEmail)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val page = if (static) staticHtml(s.staticPage, s.domain) else null
        return NaiveBundle(env, SecretString("$json\n"), clients, page, credentials)
    }

    private fun siteHandler(upstream: String): JsonObject = buildJsonObject {
        if (upstream.isEmpty()) {
            put("handler", "file_server")
            put("root", "/var/www/naiveproxy")
        } else {
            val uri = URI(upstream)
            val tls = uri.scheme == "https"
            val port = if (uri.port != -1) uri.port else if (tls) 443 else 80
            put("handler", "reverse_proxy")
            putJsonArray("upstreams") { addJsonObject { put("dial", HostPort.format(uri.host, port)) } }
            putJsonObject("headers") {
                putJsonObject("request") {
                    putJsonObject("set") { putJsonArray("Host") { add(uri.authority) } }
                }
            }
            if (tls) putJsonObject("transport") {
                put("protocol", "http")
                putJsonObject("tls") { put("server_name", uri.host) }
            }
        }
    }

    private val reserved = Regex(
        "naiveproxy|naive|proxy|vpn|hysteria|hy2|vless|xray|reality|caddy|shadowsocks|socks|tunnel|wireguard|ssh",
        RegexOption.IGNORE_CASE,
    )

    internal fun staticHtml(page: StaticPage, domain: String): String {
        val site = domain.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;")
            .replace(reserved) { match -> match.value.map { "&#${it.code};" }.joinToString("") }
        val (title, color, body) = when (page) {
            StaticPage.STUDIO -> Triple("Studio notes", "#55394a", """
                <p>An independent practice in typography and print.</p>
                <h2>On the worktable</h2><p>A pocket atlas of letterforms collected from old shop signs.</p>
            """)
            StaticPage.JOURNAL -> Triple("Field journal", "#294c60", """
                <article><h2>Low tide</h2><p>The first light caught the sand banks before it reached the quay.</p></article>
                <article><h2>Inland</h2><p>We followed the stream to a stone bridge hidden by alder trees.</p></article>
            """)
            StaticPage.LIBRARY -> Triple("Reading room", "#684730", """
                <p>Selections from the open shelves</p>
                <ol><li><cite>Walden</cite> · Henry David Thoreau</li><li><cite>Orlando</cite> · Virginia Woolf</li>
                <li><cite>The Wind in the Willows</cite> · Kenneth Grahame</li></ol>
            """)
            StaticPage.GARDEN -> Triple("Seasonal garden", "#305542", """
                <h2>Greenhouse calendar</h2><dl><dt>Early spring</dt><dd>Sow basil in trays under glass.</dd>
                <dt>Late spring</dt><dd>Move the seedlings to a sheltered corner outside.</dd></dl>
            """)
            StaticPage.GALLERY -> Triple("Open gallery", "#35364c", """
                <figure><div style="height:14rem;background:linear-gradient(155deg,#d9bc9d 35%,#788b95 35% 64%,#414f57 64%)"></div>
                <figcaption>Study in three colours · No. 1</figcaption></figure>
            """)
        }
        return """
            <!doctype html>
            <html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>$title · $site</title>
            <style>body{margin:12vh auto;padding:2rem;max-width:42rem;color:$color;background:#faf9f6;font:1.2rem/1.6 Georgia,serif}h1{font-size:2.6rem;border-top:2px solid;padding-top:1rem}</style>
            </head><body><main><small>$site</small><h1>$title</h1>$body</main></body></html>
        """.trimIndent() + "\n"
    }
}
