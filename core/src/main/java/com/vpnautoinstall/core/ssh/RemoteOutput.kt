package com.vpnautoinstall.core.ssh

import com.vpnautoinstall.core.deploy.HysteriaBundle
import com.vpnautoinstall.core.deploy.InstallBundle
import com.vpnautoinstall.core.deploy.NaiveBundle
import com.vpnautoinstall.core.deploy.XrayBundle
import com.vpnautoinstall.core.model.DetectedService
import com.vpnautoinstall.core.model.DetectionReport
import com.vpnautoinstall.core.model.RemoteResult
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnStatus
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Only sanitized progress lines reach onLog. The result frame is never logged. */
class RemoteOutput(
    private val protocol: VpnProtocol? = null,
    secrets: Collection<String> = emptyList(),
    private val onLog: (String) -> Unit = {},
) {
    private val sensitive = secrets.asSequence()
        .flatMap { sequenceOf(it, CONTROL.replace(it, "")) }
        .filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }.toList()
    private val payload = StringBuilder()
    private var started = false
    private var finished = false

    fun onLine(line: String) {
        val text = line.trimEnd('\r', '\n')
        when {
            text == BEGIN -> {
                if (started) invalid()
                started = true
            }
            text == END -> {
                if (!started || finished) invalid()
                finished = true
            }
            started && !finished -> {
                if (payload.length + text.length > 65536) invalid()
                payload.appendLine(text)
            }
            else -> onLog(redact(text))
        }
    }

    private fun mask(value: String): String {
        var safe = if (protocol == VpnProtocol.VLESS_REALITY) XRAY_SECRET.replace(value, MASK) else value
        for (secret in sensitive) safe = safe.replace(secret, MASK)
        return safe
    }

    fun redact(value: String): String {
        val masked = mask(value)
        // A short secret may already have masked the prefix of a longer, split one.
        // Restart longest-first matching from the normalized original in that case.
        return if (CONTROL.containsMatchIn(masked)) mask(CONTROL.replace(value, "")) else masked
    }

    fun toRemoteResult(exitCode: Int, requireRemoved: Boolean = false): RemoteResult {
        val data = result(exitCode)
        val removed = if ("removed" in data) data.flag("removed") else false
        if (requireRemoved && !removed) throw InstallError("uninstall", "Сервер не подтвердил удаление.")
        val pin = data.text("pin_sha256")
        if (pin.isNotEmpty() && !pin.matches(Regex("[a-fA-F0-9]{64}"))) invalid()
        return RemoteResult(
            protocol = protocol?.id.orEmpty(),
            version = redact(data.text("version")),
            pinSha256 = pin,
            backupPath = redact(data.text("backup_path")),
            publicIp = redact(data.text("public_ip")),
            removed = removed,
        )
    }

    fun toVpnStatus(exitCode: Int): VpnStatus {
        val data = result(exitCode)
        return VpnStatus(
            active = data.flag("active"),
            listening = data.flag("listening"),
            portHopping = data.flag("port_hopping"),
            version = redact(data.text("version", required = true)),
        )
    }

    fun toDetectionReport(exitCode: Int): DetectionReport {
        val services = result(exitCode)["services"] as? JsonObject ?: invalid()
        return DetectionReport(VpnProtocol.entries.associateWith { protocol ->
            val service = services[protocol.id] as? JsonObject ?: invalid()
            val ports = service["listening_ports"] as? JsonArray ?: invalid()
            val version = service.text("version", required = true)
            if (ports.size > 32 || !version.matches(Regex("v?[0-9A-Za-z._+-]{0,32}"))) invalid()
            DetectedService(
                configPresent = service.flag("config_present"),
                unitPresent = service.flag("unit_present"),
                active = service.flag("active"),
                listeningPorts = ports.map {
                    val port = (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: invalid()
                    if (!port.matches(Regex("(udp|tcp):[1-9][0-9]{0,4}")) ||
                        port.substringAfter(':').toInt() > 65535) invalid()
                    port
                },
                version = redact(version),
                portHopping = service.flag("port_hopping"),
            )
        })
    }

    private fun result(exitCode: Int): JsonObject {
        if (!finished) invalid()
        val data = try {
            Json.parseToJsonElement(payload.toString()) as? JsonObject ?: invalid()
        } catch (_: IllegalArgumentException) {
            invalid() // JSON decoding exceptions include the failing input.
        }
        if (!data.flag("ok") || exitCode != 0) {
            throw InstallError(
                stage = redact(data.text("stage")).ifBlank { "remote" },
                message = redact(data.text("message")).ifBlank { "Ошибка выполнения команды на сервере." },
                journal = redact(data.text("journal")),
                backupPath = redact(data.text("backup_path")),
            )
        }
        return data
    }

    private fun JsonObject.flag(key: String) =
        (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: invalid()

    private fun JsonObject.text(key: String, required: Boolean = false): String {
        if (!required && key !in this) return ""
        return (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalid()
    }

    private fun invalid(): Nothing = throw InstallError("remote", "Неверный или неполный ответ сервера.")

    companion object {
        private const val BEGIN = "___HY2_RESULT_BEGIN___"
        private const val END = "___HY2_RESULT_END___"
        private const val MASK = "••••••"
        private val CONTROL = Regex("""[\x00-\x09\x0b-\x1f\x7f-\x9f]""")
        private val XRAY_SECRET = Regex(
            """[a-zA-Z0-9_-]{43,}|[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}""",
        )

        fun forDeployment(
            endpoint: ServerRecord,
            protocol: VpnProtocol?,
            bundle: InstallBundle?,
            onLog: (String) -> Unit,
        ): RemoteOutput {
            val secrets = buildList {
                endpoint.sshPassword?.let { add(it.reveal()) }
                endpoint.sshPassphrase?.let { add(it.reveal()) }
                endpoint.sshPrivateKey?.let { addAll(it.reveal().lines()) }
                endpoint.proxy?.let {
                    val user = it.username.orEmpty()
                    val password = it.password?.reveal().orEmpty()
                    add(user)
                    add(password)
                    add(Base64.getEncoder().encodeToString("$user:$password".encodeToByteArray()))
                }
                bundle?.clients?.values?.forEach { add(it.reveal()) }
                when (bundle) {
                    is HysteriaBundle -> bundle.obfsPassword?.let { add(it.reveal()) }
                    is NaiveBundle -> bundle.authCredentials.forEach {
                        add(it.reveal())
                        add(Base64.getDecoder().decode(it.reveal()).decodeToString())
                    }
                    is XrayBundle -> {
                        add(bundle.shortId.reveal())
                        add(bundle.privateKey.reveal())
                        add(bundle.publicKey)
                    }
                    null -> Unit
                }
            }
            return RemoteOutput(protocol, secrets, onLog)
        }
    }
}
