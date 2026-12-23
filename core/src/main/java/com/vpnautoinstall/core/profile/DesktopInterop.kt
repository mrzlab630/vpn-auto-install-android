package com.vpnautoinstall.core.profile

import com.vpnautoinstall.core.config.CoreConfig.Profile as ProfileConfig
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.model.CloudMeta
import com.vpnautoinstall.core.model.NaiveTransport
import com.vpnautoinstall.core.model.Profile
import com.vpnautoinstall.core.model.RealityTransport
import com.vpnautoinstall.core.model.RemoteResult
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.StaticPage
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import com.vpnautoinstall.core.util.HostPort
import com.vpnautoinstall.core.util.displayLabel
import java.net.URI
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.serialization.json.*

data class MergeResult(val merged: List<ServerRecord>, val addedCount: Int, val skippedCount: Int)

object DesktopInterop {
    private val schemes = mapOf(
        "hysteria2" to VpnProtocol.HYSTERIA2,
        "vless" to VpnProtocol.VLESS_REALITY,
        "naive+https" to VpnProtocol.NAIVEPROXY,
        "naive+quic" to VpnProtocol.NAIVEPROXY,
    )

    /** Only client URIs may cross the sharing boundary, never server configs. */
    fun clientUri(profile: Profile): String {
        val uri = requireNotNull(profile.uri).reveal()
        require(ProfileGenerator.fitsQr(uri))
        val parsed = runCatching { URI(uri) }.getOrNull()
        require(parsed != null && schemes[parsed.scheme]?.id == profile.protocol &&
            !parsed.host.isNullOrEmpty() && !parsed.rawUserInfo.isNullOrEmpty() && parsed.port in 1..65535)
        return uri
    }

    fun exportTxt(host: String, settings: VpnSettings, profiles: List<Profile>): String {
        val literal = host.removeSurrounding("[", "]")
        SettingsValidator.host(literal)
        val address = HostPort.format(literal, settings.listenPort)
        val label = VpnProtocol.fromId(settings.protocol).displayLabel
        return profiles.joinToString("\n", prefix = "# $label · $address\n", postfix = "\n") {
            clientUri(it)
        }
    }

    fun exportJson(
        host: String,
        settings: VpnSettings,
        remote: RemoteResult,
        profiles: List<Profile>,
        createdAtIso: String,
    ): String {
        SettingsValidator.host(host.removeSurrounding("[", "]"))
        // Allow-list desktop fields. Serializing ServerRecord or RemoteResult directly
        // would include SSH credentials, REALITY private material and server configs.
        return buildJsonObject {
            put("created_at", createdAtIso)
            put("host", host)
            put("settings", settings.desktopSettings())
            putJsonObject("remote") {
                put("ok", true)
                put("version", remote.version)
                put("pin_sha256", remote.pinSha256)
                put("backup_path", remote.backupPath)
                put("public_ip", remote.publicIp)
                remote.publicKey?.let { put("public_key", it) }
            }
            putJsonArray("profiles") {
                profiles.forEach {
                    addJsonObject {
                        put("name", it.name)
                        put("uri", clientUri(it))
                    }
                }
            }
        }.toString()
    }

    private fun VpnSettings.desktopSettings() = buildJsonObject {
        put("protocol", protocol)
        put("listen_port", listenPort)
        put("domain", domain)
        put("sni", sni)
        putJsonArray("dns") { dns.forEach { add(it) } }
        mtu?.let { put("mtu", it) }
        put("client_name", clientName)
        put("prefix", prefix)
        put("profile_count", profileCount)
        put("reinstall", reinstall)
        put("tls_mode", tlsMode.name.lowercase())
        put("acme_email", acmeEmail)
        put("masquerade_url", masqueradeUrl)
        put("enable_obfs", obfuscate)
        put("enable_port_hopping", portHopping)
        put("hop_start", hopStart)
        put("hop_end", hopEnd)
        put("reality_dest", realityDest)
        put("reality_dest_port", realityDestPort)
        put("reality_sni", realitySni)
        put("reality_transport", if (realityTransport == RealityTransport.TCP) "tcp_vision" else "xhttp")
        put("reality_fingerprint", realityFingerprint)
        put("xhttp_path", xhttpPath)
        put("xhttp_mode", xhttpMode)
        put("xhttp_xmux", xhttpXmux)
        put("naive_transport", naiveTransport.name.lowercase())
        put("static_page", staticPage.name.lowercase())
        put("reverse_proxy", reverseProxy)
    }

    fun importDesktopJson(rawJson: String): List<ServerRecord> = try {
        when (val json = Json.parseToJsonElement(rawJson.removePrefix("\uFEFF"))) {
            is JsonArray -> json.map { readRecord(it.jsonObject, library = true) }
            is JsonObject -> json["records"]?.jsonArray?.map { readRecord(it.jsonObject, library = true) }
                ?: listOf(readRecord(json, library = false))
            else -> error("Invalid root")
        }
    } catch (_: Exception) {
        // Parser exceptions may echo the failing JSON or an entire client URI.
        throw IllegalArgumentException("Неверный формат файла или профиля VPN.")
    }

    private fun JsonObject.text(vararg names: String): String? =
        names.firstNotNullOfOrNull { (get(it) as? JsonPrimitive)?.contentOrNull }

    private fun JsonObject.number(vararg names: String) = text(*names)?.toInt()
    private fun JsonObject.flag(vararg names: String) = text(*names)?.toBooleanStrict() ?: false
    private fun JsonObject.child(name: String) = get(name)?.takeUnless { it is JsonNull }?.jsonObject

    private fun readRecord(record: JsonObject, library: Boolean): ServerRecord {
        val ssh = record.child("ssh") ?: JsonObject(emptyMap())
        val host = requireNotNull(record.text("host") ?: ssh.text("host")).removeSurrounding("[", "]")
        val fields = record.child("settings")
        val remote = record.child("remote") ?: record.child("result") ?: JsonObject(emptyMap())
        val list = (record["profiles"] ?: remote["profiles"])?.jsonArray.orEmpty()
        val sshOnly = library && fields.isNullOrEmpty() && list.isEmpty()
        require(sshOnly || list.size in ProfileConfig.MIN_PROFILES..ProfileConfig.MAX_PROFILES)
        val settings = if (sshOnly) null else {
            val first = list.first()
            val uri = if (first is JsonObject) first.text("uri") else first.jsonPrimitive.contentOrNull
            val scheme = requireNotNull(uri).substringBefore(':')
            val protocol = requireNotNull(schemes[scheme])
            val data = fields ?: JsonObject(emptyMap())
            val declared = data.text("protocol") ?: record.text("protocol")
            require(declared == null || declared == protocol.id)
            data.readSettings(protocol, list.size, scheme).also {
                SettingsValidator.listener(protocol, it.listenPort)
            }
        }
        val profiles = list.mapIndexed { index, item ->
            val obj = item as? JsonObject
            val raw = if (obj == null) item.jsonPrimitive.content else requireNotNull(obj.text("uri"))
            val secret = SecretString(raw)
            val name = obj?.text("name", "username") ?: "client${index + 1}"
            Profile(name, requireNotNull(settings).protocol, secret, secret).also { clientUri(it) }
        }
        val cloud = (record.child("cloud") ?: record.child("cloud_meta"))?.let {
            CloudMeta(
                provider = it.text("provider").orEmpty(),
                instanceId = it.text("instance_id").orEmpty(),
                region = it.text("region").orEmpty(),
                plan = it.text("plan").orEmpty(),
                accountId = it.text("account_id"),
            )
        }
        // Only a library can carry SSH credentials. Do not import SSH trust decisions;
        // a new host still goes through local fingerprint confirmation.
        fun sshSecret(key: String) = if (library) {
            (record.text("ssh_$key") ?: ssh.text(key))?.takeIf { it.isNotEmpty() }?.let(::SecretString)
        } else null
        return ServerRecord(
            id = record.text("id")?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            name = record.text("name", "label", "display_name")?.takeIf { it.isNotBlank() } ?: host,
            host = host,
            sshPort = record.number("ssh_port") ?: ssh.number("port") ?: Ssh.DEFAULT_PORT,
            sshUser = record.text("ssh_user", "ssh_username") ?: ssh.text("username", "user") ?: "root",
            sshPassword = sshSecret("password"),
            sshPrivateKey = sshSecret("private_key"),
            sshPassphrase = sshSecret("passphrase"),
            settings = settings,
            result = settings?.let {
                RemoteResult(
                    protocol = it.protocol,
                    profiles = profiles,
                    publicKey = remote.text("public_key"),
                    version = remote.text("version").orEmpty(),
                    pinSha256 = remote.text("pin_sha256").orEmpty(),
                    backupPath = remote.text("backup_path").orEmpty(),
                    publicIp = remote.text("public_ip").orEmpty(),
                )
            },
            cloud = cloud,
            createdAt = record.text("created_at")?.takeIf { it.isNotBlank() }?.let { stamp ->
                stamp.toLongOrNull() ?: runCatching { Instant.parse(stamp).toEpochMilli() }.getOrElse {
                    LocalDateTime.parse(stamp).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                }
            } ?: System.currentTimeMillis(),
        ).also(SettingsValidator::endpoint)
    }

    private fun JsonObject.readSettings(kind: VpnProtocol, count: Int, scheme: String): VpnSettings {
        val defaults = VpnSettings(kind.id)
        return defaults.copy(
            port = number("listen_port", "port"),
            domain = text("domain").orEmpty(),
            sni = text("sni", "reality_sni").orEmpty(),
            dns = (get("dns") as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty(),
            mtu = number("mtu"),
            clientName = text("client_name").orEmpty(),
            prefix = text("prefix", "profile_prefix", "user_prefix") ?: defaults.prefix,
            profileCount = count,
            reinstall = flag("reinstall"),
            tlsMode = text("tls_mode")?.let { TlsMode.valueOf(it.uppercase()) } ?: defaults.tlsMode,
            acmeEmail = text("acme_email").orEmpty(),
            masqueradeUrl = text("masquerade_url") ?: defaults.masqueradeUrl,
            obfuscate = flag("enable_obfs", "obfuscate"),
            portHopping = flag("enable_port_hopping", "port_hopping"),
            hopStart = number("hop_start") ?: defaults.hopStart,
            hopEnd = number("hop_end") ?: defaults.hopEnd,
            realityDest = text("reality_dest").orEmpty(),
            realityDestPort = number("reality_dest_port") ?: defaults.realityDestPort,
            realityFingerprint = text("reality_fingerprint", "reality_fp", "fingerprint", "fp") ?: defaults.realityFingerprint,
            realityTransport = when (text("reality_transport")?.lowercase()) {
                "xhttp" -> RealityTransport.XHTTP
                null, "tcp", "tcp_vision" -> RealityTransport.TCP
                else -> error("Invalid transport")
            },
            xhttpPath = text("xhttp_path") ?: defaults.xhttpPath,
            xhttpMode = text("xhttp_mode") ?: defaults.xhttpMode,
            xhttpXmux = flag("xhttp_xmux", "enable_xhttp_xmux", "enable_xmux", "xmux"),
            naiveTransport = text("naive_transport")?.let { NaiveTransport.valueOf(it.uppercase()) }
                ?: if (scheme == "naive+quic") NaiveTransport.QUIC else NaiveTransport.HTTPS,
            staticPage = text("static_page")?.let { StaticPage.valueOf(it.uppercase()) } ?: defaults.staticPage,
            reverseProxy = text("reverse_proxy").orEmpty(),
        )
    }

    private data class Endpoint(val host: String, val protocol: String, val port: Int?, val domain: String)

    fun mergeImportedRecords(existing: List<ServerRecord>, imported: List<ServerRecord>): MergeResult {
        fun ServerRecord.endpoint() = Endpoint(
            host.removeSurrounding("[", "]").lowercase(), protocolLabel, settings?.listenPort,
            settings?.domain.orEmpty().lowercase(),
        )
        val ids = existing.mapTo(mutableSetOf()) { it.id }
        val endpoints = existing.mapTo(mutableSetOf()) { it.endpoint() }
        val merged = existing.toMutableList()
        for (server in imported) {
            val endpoint = server.endpoint()
            if (server.id in ids || endpoint in endpoints) continue
            ids += server.id
            endpoints += endpoint
            merged += server
        }
        val added = merged.size - existing.size
        return MergeResult(merged, added, imported.size - added)
    }
}
