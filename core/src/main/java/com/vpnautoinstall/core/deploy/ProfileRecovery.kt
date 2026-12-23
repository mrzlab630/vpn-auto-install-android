package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.config.CoreConfig
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.crypto.X25519
import com.vpnautoinstall.core.model.*
import com.vpnautoinstall.core.profile.ProfileGenerator
import com.vpnautoinstall.core.ssh.InstallError
import com.vpnautoinstall.core.ssh.SshExecutor
import com.vpnautoinstall.core.ssh.SshSessionFactory
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import kotlinx.serialization.json.*

data class RecoveredProtocol(
    val protocol: VpnProtocol,
    val settings: VpnSettings,
    val result: RemoteResult,
    val ipv6: Boolean = false,
) {
    val profiles get() = result.profiles
}

/** The only data sent to the server is this fixed read-only program. Never forward output to onLog. */
object ProfileRecovery {
    private const val HY2 = "/etc/hysteria/config.yaml"
    private const val CERT = "/etc/hysteria/server.crt"
    private const val HOP = "/etc/systemd/system/hysteria-porthopping.service"
    private const val HOP_ALT = "/etc/systemd/system/hysteria-port-hopping.service"
    private const val XRAY = "/usr/local/etc/xray/config.json"
    private const val NAIVE = "/etc/naiveproxy/config.json"
    private val ALLOWED_PATHS = setOf(HY2, CERT, HOP, HOP_ALT, XRAY, NAIVE)
    internal val RECOVERY_SCRIPT = """
        export LC_ALL=C
        set -o pipefail
        for path in ${ALLOWED_PATHS.joinToString(" ")}; do
            [ -f "${'$'}path" ] && [ ! -L "${'$'}path" ] && [ -r "${'$'}path" ] || continue
            [ "${'$'}(wc -c < "${'$'}path")" -le ${Ssh.RECOVERY_FILE_CAP_BYTES} ] || continue
            printf '%s\t' "${'$'}path"
            head -c ${Ssh.RECOVERY_FILE_CAP_BYTES + 1} < "${'$'}path" | base64 | tr -d '\n' || exit 1
            printf '\n'
        done
        exit 0
    """.trimIndent() + "\n"

    fun recover(factory: SshSessionFactory, endpoint: ServerRecord): List<RecoveredProtocol> {
        val files = mutableMapOf<String, ByteArray>()
        val session = factory.connect(endpoint)
        try {
            val status = SshExecutor.execute(
                session, endpoint, "bash -s", { collectLine(it, files) },
                stdinBytes = RECOVERY_SCRIPT.encodeToByteArray(), maxBytes = Ssh.RECOVERY_OUTPUT_CAP_BYTES,
            )
            if (status != 0) throw InstallError("recover", "Не удалось прочитать конфигурации с VPS.")
            return parseFiles(endpoint.host, files)
        } finally {
            files.values.forEach { it.fill(0) }
            session.disconnect()
        }
    }

    internal fun collectLine(line: String, files: MutableMap<String, ByteArray>) {
        val path = line.substringBefore('\t', "")
        if (path !in ALLOWED_PATHS) return
        val encoded = line.substringAfter('\t')
        if (path in files || encoded.length > (Ssh.RECOVERY_FILE_CAP_BYTES + 2) / 3 * 4) invalid()
        val decoded = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            invalid()
        }
        if (decoded.size > Ssh.RECOVERY_FILE_CAP_BYTES || Base64.getEncoder().encodeToString(decoded) != encoded) {
            decoded.fill(0)
            invalid()
        }
        files[path] = decoded
    }

    private fun invalid(): Nothing =
        throw InstallError("recover", "Не удалось разобрать конфигурацию VPN на VPS. Проверьте формат и размер файлов.")

    internal fun parseFiles(host: String, files: Map<String, ByteArray>): List<RecoveredProtocol> {
        // Decoder, certificate and validation exceptions can contain fragments of the source.
        val found: List<RecoveredProtocol> = try {
            require(files.all { (path, bytes) -> path in ALLOWED_PATHS && bytes.size <= Ssh.RECOVERY_FILE_CAP_BYTES })
            buildList {
                files[HY2]?.let { add(hysteria(host, it.text(), files)) }
                files[XRAY]?.let { add(xray(host, it.text())) }
                files[NAIVE]?.let { add(naive(host, it.text())) }
            }
        } catch (_: Exception) {
            invalid()
        }
        if (found.isEmpty()) throw InstallError("recover", "На VPS не найдены конфигурации VPN AutoInstall.")
        return found
    }

    private fun ByteArray.text() = decodeToString(throwOnInvalidSequence = true)

    private fun recovered(
        host: String, settings: VpnSettings, bundle: InstallBundle, pin: String = "", ipv6: Boolean = false,
    ): RecoveredProtocol {
        // Caddy's certificates.automate format may omit the installation-only ACME contact.
        // Validate the remaining fields without inventing a contact in the recovered record.
        if (bundle is NaiveBundle && settings.acmeEmail.isEmpty()) {
            SettingsValidator.validate(settings.copy(acmeEmail = "unused@example.invalid"))
        } else SettingsValidator.validate(settings)
        val remote = RemoteResult(
            settings.protocol, publicKey = (bundle as? XrayBundle)?.publicKey, pinSha256 = pin, publicIp = host,
        )
        val profiles = ProfileGenerator.buildProfiles(host, settings, bundle, remote)
        return RecoveredProtocol(bundle.protocol, settings, remote.copy(profiles = profiles), ipv6)
    }

    private fun MutableMap<String, SecretString>.client(name: String, value: String) {
        require(size < CoreConfig.Profile.MAX_PROFILES && name !in this)
        require(name.isNotBlank() && value.isNotBlank() && (name + value).none { it.isISOControl() })
        put(name, SecretString(value))
    }

    private fun hysteria(host: String, text: String, files: Map<String, ByteArray>): RecoveredProtocol {
        val yaml = Yaml(text)
        require(yaml["auth", "type"] == "userpass")
        val clients = linkedMapOf<String, SecretString>()
        yaml.children("auth", "userpass").forEach { (name, value) -> clients.client(name, value) }
        val acmeDomain = yaml.first("acme", "domains")
        val certificate = if (acmeDomain != null) null else {
            CertificateFactory.getInstance("X.509").generateCertificate(files.getValue(CERT).inputStream()) as X509Certificate
        }
        val domain = acmeDomain ?: (certificate?.subjectAlternativeNames
            ?.firstOrNull { it.firstOrNull() == 2 }?.getOrNull(1) as? String)
            ?: Regex("""(?:^|,)\s*CN=([^,]+)""", RegexOption.IGNORE_CASE)
                .find(requireNotNull(certificate).subjectX500Principal.name)!!.groupValues[1]
        val pin = certificate?.let {
            MessageDigest.getInstance("SHA-256").digest(it.encoded).joinToString("") { b -> "%02X".format(b) }
        }.orEmpty()
        val obfs = when (yaml["obfs", "type"]) {
            null -> null
            "salamander" -> SecretString(requireNotNull(yaml["obfs", "salamander", "password"]).also { require(it.isNotBlank()) })
            else -> invalid()
        }
        val range = Regex("""--dport\s+(\d+):(\d+)""")
        val hop = listOfNotNull(files[HOP], files[HOP_ALT]).firstNotNullOfOrNull { range.find(it.text()) }
        val settings = VpnSettings(
            VpnProtocol.HYSTERIA2.id, port = requireNotNull(yaml["listen"]).substringAfterLast(':').toInt(),
            profileCount = clients.size, domain = domain,
            tlsMode = if (certificate == null) TlsMode.ACME else TlsMode.SELF_SIGNED,
            acmeEmail = yaml["acme", "email"].orEmpty(),
            masqueradeUrl = requireNotNull(yaml["masquerade", "proxy", "url"]), obfuscate = obfs != null,
        ).let { s ->
            if (hop == null) s else s.copy(
                portHopping = true, hopStart = hop.groupValues[1].toInt(), hopEnd = hop.groupValues[2].toInt(),
            )
        }
        return recovered(host, settings, HysteriaBundle("", SecretString(""), clients, obfs), pin)
    }

    /** Only the installer subset: indentation maps, scalar values and scalar sequences. No tags or aliases. */
    private class Yaml(text: String) {
        private val values = linkedMapOf<List<String>, String>()
        private val lists = mutableMapOf<List<String>, MutableList<String>>()

        init {
            val parents = mutableListOf<Pair<Int, String>>()
            val seen = mutableSetOf<List<String>>()
            text.lineSequence().forEachIndexed { index, line ->
                require(index < 2048 && line.length <= 4096 && '\t' !in line)
                val body = line.trim()
                if (body.isEmpty() || body.startsWith('#') || body == "---" || body == "...") return@forEachIndexed
                val indent = line.indexOfFirst { it != ' ' }
                val item = body.startsWith("- ")
                while (parents.isNotEmpty() && (parents.last().first > indent || !item && parents.last().first == indent)) {
                    parents.removeAt(parents.lastIndex)
                }
                require(parents.size <= 12)
                val path = parents.map { it.second }
                if (item) {
                    require(path.isNotEmpty())
                    lists.getOrPut(path) { mutableListOf() }.add(scalar(body.drop(2).trim()))
                } else {
                    val split = if (body.first() in "\"'") body.indexOf(':', quotedEnd(body)) else body.indexOf(':')
                    require(split > 0)
                    val key = scalar(body.take(split).trim())
                    val value = body.substring(split + 1).trim()
                    require(seen.add(path + key))
                    if (value.isEmpty() || value.startsWith('#')) parents.add(indent to key)
                    else values[path + key] = scalar(value)
                }
            }
        }

        private fun quotedEnd(s: String): Int {
            var i = 1
            while (i < s.length) {
                when {
                    s[0] == '"' && s[i] == '\\' -> i += 2
                    s[0] == '\'' && s.startsWith("''", i) -> i += 2
                    s[i] == s[0] -> return i + 1
                    else -> i++
                }
            }
            invalid()
        }

        private fun scalar(s: String): String {
            if (s.first() !in "\"'") return s.substringBefore(" #").trimEnd()
            val end = quotedEnd(s)
            val tail = s.drop(end).trim()
            require(tail.isEmpty() || tail.startsWith('#'))
            return if (s.first() == '"') Json.parseToJsonElement(s.take(end)).jsonPrimitive.content
            else s.substring(1, end - 1).replace("''", "'")
        }

        operator fun get(vararg path: String) = values[path.toList()]
        fun first(vararg path: String): String? {
            val key = path.toList()
            lists[key]?.let { return it.first() }
            val inline = values[key] ?: return null
            require(inline.startsWith('[') && inline.endsWith(']'))
            return scalar(inline.drop(1).dropLast(1).substringBefore(',').trim())
        }
        fun children(vararg path: String) = values.filterKeys {
            it.size == path.size + 1 && it.dropLast(1) == path.toList()
        }.mapKeys { it.key.last() }
    }

    private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.contentOrNull
    private fun JsonObject.obj(name: String) = getValue(name).jsonObject
    private fun JsonObject.objects(name: String) = get(name)?.jsonArray.orEmpty().map { it.jsonObject }
    private fun JsonObject.strings(name: String) = get(name)?.jsonArray.orEmpty().map { it.jsonPrimitive.contentOrNull!! }

    private fun xray(host: String, text: String): RecoveredProtocol {
        val inbound = Json.parseToJsonElement(text).jsonObject.objects("inbounds").first {
            it.text("protocol") == "vless" && (it["streamSettings"] as? JsonObject)?.text("security") == "reality"
        }
        val stream = inbound.obj("streamSettings")
        val reality = stream.obj("realitySettings")
        val secret = requireNotNull(reality.text("privateKey"))
        val scalar = Base64.getUrlDecoder().decode(secret)
        val publicKey = try {
            Base64.getUrlEncoder().withoutPadding().encodeToString(X25519.publicKey(scalar))
        } finally {
            scalar.fill(0)
        }
        val sid = reality.strings("shortIds").first()
        require(sid.matches(Regex("(?:[a-fA-F0-9]{2}){0,8}")))
        val dest = requireNotNull(reality.text("dest"))
        val xhttp = when (stream.text("network")) {
            "tcp" -> null
            "xhttp" -> stream.obj("xhttpSettings")
            else -> invalid()
        }
        val clients = linkedMapOf<String, SecretString>()
        inbound.obj("settings").objects("clients").forEachIndexed { index, client ->
            var n = index + 1
            var name = client.text("email").orEmpty()
            while (name.isBlank() || name in clients) name = "client${n++}"
            clients.client(name, requireNotNull(client.text("id")))
        }
        val extra = xhttp?.get("extra")
        val xmux = when (extra) {
            is JsonObject -> "xmux" in extra
            is JsonPrimitive -> "xmux" in Json.parseToJsonElement(extra.content).jsonObject
            else -> false
        }
        val settings = VpnSettings(
            VpnProtocol.VLESS_REALITY.id, port = requireNotNull(inbound.text("port")).toInt(),
            profileCount = clients.size, realityDest = dest.substringBeforeLast(':').removeSurrounding("[", "]"),
            realityDestPort = dest.substringAfterLast(':').toInt(), sni = reality.strings("serverNames").first(),
            realityTransport = if (xhttp != null) RealityTransport.XHTTP else RealityTransport.TCP,
            xhttpPath = xhttp?.text("path") ?: "/", xhttpMode = xhttp?.text("mode") ?: "auto",
            xhttpXmux = xmux, realityFingerprint = "chrome",
        )
        val bundle = XrayBundle("", SecretString(""), clients, SecretString(""), publicKey, SecretString(sid))
        // A malformed config must not reflect the private value through a public client field.
        val privateToken = secret.trimEnd('=')
        require(privateToken !in settings.toString() && clients.none { (name, id) ->
            privateToken in name || privateToken in id.reveal()
        })
        return recovered(host, settings, bundle, ipv6 = ':' in inbound.text("listen").orEmpty())
    }

    private fun naive(host: String, text: String): RecoveredProtocol {
        val apps = Json.parseToJsonElement(text).jsonObject.obj("apps")
        val tls = apps.obj("tls")
        val policy = (tls["automation"] as? JsonObject)?.objects("policies")?.firstOrNull()
        val domain = policy?.strings("subjects")?.firstOrNull() ?: run {
            val first = tls.obj("certificates").getValue("automate").jsonArray.first()
            if (first is JsonObject) requireNotNull(first.text("domain")) else first.jsonPrimitive.content
        }
        val email = policy?.objects("issuers")?.firstNotNullOfOrNull { it.text("email") }
        val (server, port, proxy) = apps.obj("http").obj("servers").values.firstNotNullOf { entry ->
            val server = entry.jsonObject
            val port = server.strings("listen").map { it.substringAfterLast(':').toInt() }.firstOrNull { it != 80 }
                ?: return@firstNotNullOf null
            val proxy = server.objects("routes").flatMap { it.objects("handle") }
                .firstOrNull { it.text("handler") == "forward_proxy" } ?: return@firstNotNullOf null
            Triple(server, port, proxy)
        }
        val routes = server.objects("routes")
        val clients = linkedMapOf<String, SecretString>()
        proxy.strings("auth_credentials").forEach { encoded ->
            val token = Base64.getDecoder().decode(encoded)
            try {
                val pair = Base64.getDecoder().decode(token)
                try {
                    val value = pair.text()
                    require(':' in value)
                    clients.client(value.substringBefore(':'), value.substringAfter(':'))
                } finally {
                    pair.fill(0)
                }
            } finally {
                token.fill(0)
            }
        }
        val reverse = routes.filter { route ->
            route.objects("match").any { domain in it.strings("host") }
        }.flatMap { it.objects("handle") }.firstOrNull { it.text("handler") == "reverse_proxy" }
        val upstream = reverse?.let {
            val scheme = if (it["transport"] is JsonObject) "https" else "http"
            "$scheme://${requireNotNull(it.objects("upstreams").first().text("dial"))}"
        }.orEmpty()
        val settings = VpnSettings(
            VpnProtocol.NAIVEPROXY.id, port = port, domain = domain, profileCount = clients.size,
            acmeEmail = email.orEmpty(), reverseProxy = upstream,
            naiveTransport = if ("h3" in server.strings("protocols")) NaiveTransport.QUIC else NaiveTransport.HTTPS,
        )
        return recovered(host, settings, NaiveBundle("", SecretString(""), clients, null, emptyList()))
    }
}
