package com.vpnautoinstall.core.cloud

import com.vpnautoinstall.core.config.CoreConfig.Vultr
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.model.VultrOs
import com.vpnautoinstall.core.model.VultrPlan
import com.vpnautoinstall.core.model.VultrRegion
import com.vpnautoinstall.core.model.validIpv4
import com.vpnautoinstall.core.model.validIpv6
import com.vpnautoinstall.core.net.ProxyTunnel
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class VultrClient internal constructor(
    private val apiKey: SecretString,
    baseUrl: String,
    proxyConfig: ProxyConfig? = null,
    private val sleeper: (Long) -> Unit = Thread::sleep,
) : VultrApi {
    constructor(apiKey: SecretString, proxyConfig: ProxyConfig? = null) :
        this(apiKey, Vultr.PRODUCTION_BASE_URL, proxyConfig)

    private val base = baseUrl.toHttpUrlOrNull() ?: throw CloudError("Vultr: неверный адрес API.")

    init {
        if (apiKey.isEmpty() || apiKey.reveal().any { it.code !in 33..126 }) {
            throw CloudError("Vultr: неверный формат API-ключа.")
        }
        if (baseUrl != Vultr.PRODUCTION_BASE_URL && !(base.scheme == "http" &&
                base.host in setOf("localhost", "127.0.0.1") && base.username.isEmpty() &&
                base.password.isEmpty() && base.query == null && base.fragment == null)
        ) throw CloudError("Vultr: недопустимый адрес API.")
    }

    private val http = if (proxyConfig == null) direct else direct.newBuilder()
        .socketFactory(ProxyTunnel.asSocketFactory(proxyConfig))
        // RouteSelector normally resolves first. Pass the original name through to TunnelSocket
        // without a local DNS lookup; the tunnel, not the placeholder IP, connects the socket.
        .dns(object : Dns {
            override fun lookup(hostname: String) =
                listOf(InetAddress.getByAddress(hostname, byteArrayOf(127, 0, 0, 1)))
        })
        .build()

    override fun toString() = "VultrClient(apiKey=••••••)"

    override fun account(): AccountInfo {
        val account = get("account").obj("account")
        return AccountInfo(account.text("name"), account.number("balance"), account.number("pending_charges", 0.0))
    }

    override fun listInstances() = pages("instances", "instances").map { it.instance() }

    override fun regions(): List<VultrRegion> =
        pages("regions", "regions").map { decode<VultrRegion>(it) }.sortedBy { it.city }

    override fun plans(): List<VultrPlan> = pages("plans", "plans")
        .filter { plan ->
            val id = plan.text("id")
            val family = plan.text("type").ifBlank { id.substringBefore('-') }
            family in Vultr.ALLOWED_PLAN_FAMILIES &&
                !id.endsWith("-v6") && !id.endsWith("-free") && plan.number("monthly_cost") > 2.50
        }
        .map { decode<VultrPlan>(it) }
        .sortedBy { it.monthlyCost }

    override fun availablePlans(regionId: String): List<String> =
        get("regions/${segment(regionId)}/availability").array("available_plans").map {
            (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content ?: invalid()
        }

    override fun images(): List<VultrOs> = pages("os", "os").map { decode<VultrOs>(it) }
        .filter { image ->
            val version = osVersion.find(image.name)?.groupValues ?: return@filter false
            val major = version[2].toIntOrNull() ?: return@filter false
            val minor = version[3].toIntOrNull() ?: 0
            image.arch == "x64" && when (version[1].lowercase()) {
                "ubuntu" -> major > 20 || (major == 20 && minor >= 4)
                "debian" -> major >= 11
                else -> false
            }
        }.sortedBy {
            when {
                it.name.startsWith("Ubuntu 24.04", true) -> 0
                it.name.startsWith("Debian 12", true) -> 1
                else -> 2
            }
        }

    override fun registerKey(publicKey: String): String {
        if (!publicKey.startsWith("ssh-") || publicKey.any { it.isISOControl() }) {
            throw CloudError("Vultr: неверный открытый ключ SSH.")
        }
        val payload = buildJsonObject {
            put("name", "vpnai-${UUID.randomUUID()}")
            put("ssh_key", publicKey)
        }
        return send("POST", "ssh-keys", payload).obj("ssh_key").id()
    }

    override fun createInstance(order: VultrOrder, jobTag: String, keyId: String): CreatedInstance {
        if (jobTag.isBlank() || order.hostname.isBlank() || order.osId <= 0) {
            throw CloudError("Vultr: проверьте параметры сервера.")
        }
        val payload = buildJsonObject {
            put("region", order.region)
            put("plan", order.plan)
            put("os_id", order.osId)
            put("hostname", order.hostname)
            put("label", order.hostname)
            put("enable_ipv6", order.enableIpv6)
            put("backups", "disabled")
            put("ddos_protection", false)
            put("activation_email", false)
            put("tags", JsonArray(listOf(JsonPrimitive(jobTag))))
            if (keyId.isNotBlank()) put("sshkey_id", JsonArray(listOf(JsonPrimitive(keyId))))
        }
        val instance = send("POST", "instances", payload).obj("instance")
        return CreatedInstance(instance.id(), SecretString(instance.text("default_password")))
    }

    override fun getInstance(instanceId: String) =
        get("instances/${segment(instanceId)}").obj("instance").instance().also {
            if (it.id != instanceId) invalid()
        }

    override fun deleteInstance(instanceId: String) =
        request("DELETE", "instances/${segment(instanceId)}") != null

    override fun findZone(domain: String): String? {
        val host = validDomain(domain)
        return pages("domains", "domains").map { it.text("domain").lowercase().trimEnd('.') }
            .filter { host == it || host.endsWith(".$it") }.maxByOrNull { it.length }
    }

    override fun upsertDns(zone: String, domain: String, ipv4: String, ipv6: String) {
        val root = validDomain(zone)
        val host = validDomain(domain)
        if (host != root && !host.endsWith(".$root")) throw CloudError("Vultr: домен вне зоны DNS.")
        if (!validIpv4(ipv4) || (ipv6.isNotEmpty() && !validIpv6(ipv6))) {
            throw CloudError("Vultr: неверный адрес для DNS.")
        }

        val path = "domains/$root/records"
        val name = if (host == root) "" else host.removeSuffix(".$root")
        val records = pages(path, "records").filter {
            it.text("name").lowercase().removeSuffix(".").let { n -> n == name || n == host || (n == "@" && name.isEmpty()) }
        }.groupBy { it.text("type").uppercase() }
        if ("CNAME" in records || records["A"].orEmpty().size > 1 || records["AAAA"].orEmpty().size > 1) {
            throw CloudError("Vultr: конфликт DNS. Проверьте CNAME и повторяющиеся записи A/AAAA.")
        }
        for ((type, value) in listOf("A" to ipv4, "AAAA" to ipv6)) {
            if (value.isEmpty()) continue
            val current = records[type]?.single()
            if (current?.text("data") == value) continue
            if (current == null) {
                send("POST", path, buildJsonObject {
                    put("name", name)
                    put("type", type)
                    put("data", value)
                    put("ttl", 300)
                })
            } else {
                send("PATCH", "$path/${current.id()}", buildJsonObject { put("data", value) })
            }
        }
    }

    private fun validDomain(domain: String): String = domain.trimEnd('.').lowercase().also {
        try {
            SettingsValidator.domain(it)
        } catch (_: IllegalArgumentException) {
            throw CloudError("Vultr: неверное доменное имя.")
        }
    }

    private fun pages(path: String, key: String): List<JsonObject> {
        val results = mutableListOf<JsonObject>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        repeat(Vultr.MAX_PAGES) {
            val page = request("GET", path, cursor = cursor, pageSize = Vultr.PAGE_SIZE) ?: invalid()
            page.array(key).forEach { item -> results.add(item as? JsonObject ?: invalid()) }
            val meta = page["meta"] ?: return results
            val links = (meta as? JsonObject ?: invalid())["links"] ?: return results
            val link = (links as? JsonObject ?: invalid())["next"]
            if (link == null || link == JsonNull) return results
            val next = (link as? JsonPrimitive)?.takeIf { it.isString }?.content ?: badCursor()
            if (next.isEmpty()) return results
            val token = cursorToken(next)
            if (!seen.add(token)) throw CloudError("Vultr: повтор курсора пагинации.")
            cursor = token
        }
        throw CloudError("Vultr: превышен лимит страниц.")
    }

    private fun cursorToken(next: String): String {
        if (tokenPattern.matches(next)) return next
        if ('?' !in next || '#' in next || next.any { it.isWhitespace() || it.isISOControl() }) badCursor()
        val link = base.resolve(next) ?: badCursor()
        if (link.scheme != base.scheme || link.host != base.host || link.port != base.port ||
            link.username.isNotEmpty() || link.password.isNotEmpty() || link.queryParameterValues("cursor").size != 1
        ) badCursor()
        // Never follow the link itself. Preserve literal + as well as percent-encoded Base64.
        val raw = link.encodedQuery?.split('&')?.singleOrNull { it.startsWith("cursor=") }
            ?.substringAfter('=') ?: badCursor()
        val token = try {
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            badCursor()
        }
        return token.takeIf(tokenPattern::matches) ?: badCursor()
    }

    private fun get(path: String) = request("GET", path) ?: invalid()
    private fun send(method: String, path: String, body: JsonObject) = request(method, path, body) ?: invalid()

    private fun request(
        method: String,
        path: String,
        body: JsonObject? = null,
        cursor: String? = null,
        pageSize: Int? = null,
    ): JsonObject? {
        // IDs and cursors can come from an untrusted response. Never replay a reflected bearer token in a URL.
        val key = apiKey.reveal()
        if (key in path.substringAfter('/', "") || cursor?.contains(key) == true) invalid()
        val url = base.newBuilder().addPathSegments(path).apply {
            if (pageSize != null) addQueryParameter("per_page", pageSize.toString())
            if (cursor != null) addQueryParameter("cursor", cursor)
        }.build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $key")
            .method(method, body?.toString()?.toRequestBody(jsonType)).build()
        val attempts = if (method == "POST") 1 else Vultr.MAX_RETRY_ATTEMPTS
        for (attempt in 1..attempts) {
            val waitMs = try {
                http.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code == 404 && method == "DELETE") return null
                    if (response.isSuccessful) {
                        if (code == 204) return JsonObject(emptyMap())
                        val raw = response.body?.string().orEmpty()
                        if (raw.isEmpty() && method != "GET") return JsonObject(emptyMap())
                        return json.parseToJsonElement(raw) as? JsonObject ?: invalid()
                    }
                    if (attempt == attempts || (code != 429 && code != 503)) httpError(code)
                    val seconds = response.header(if (code == 503) RETRY_503 else "Retry-After")
                        ?.toLongOrNull()?.takeIf { it >= 0 }
                    seconds?.coerceAtMost(30)?.times(1000) ?: (500L shl (attempt - 1)) + Random.nextLong(250)
                }
            } catch (e: CloudError) {
                throw e
            } catch (_: IOException) {
                throw CloudError("Vultr: ошибка соединения. Проверьте сеть и прокси.")
            } catch (_: RuntimeException) {
                invalid()
            }
            sleeper(waitMs)
        }
        invalid()
    }

    private fun httpError(code: Int): Nothing = throw CloudError(when (code) {
        401 -> "Vultr: HTTP 401 — проверьте API-ключ и разрешённые IP в Vultr Access Control."
        403 -> "Vultr: HTTP 403 — доступ запрещён. Проверьте права ключа и Vultr Access Control."
        else -> "Vultr: HTTP $code — запрос отклонён."
    })

    private fun JsonObject.obj(key: String) = this[key] as? JsonObject ?: invalid()
    private fun JsonObject.array(key: String) = this[key] as? JsonArray ?: invalid()
    private fun JsonObject.text(key: String): String = when (val value = this[key]) {
        null, JsonNull -> ""
        is JsonPrimitive -> value.content
        else -> invalid()
    }
    private fun JsonObject.number(key: String, default: Double? = null) =
        text(key).toDoubleOrNull()?.takeIf { it.isFinite() } ?: default ?: invalid()
    private fun JsonObject.id() = segment(text("id"))
    private fun JsonObject.instance() = decode<VultrInstance>(this).also { segment(it.id) }
    private inline fun <reified T> decode(data: JsonObject): T = try {
        json.decodeFromJsonElement<T>(data)
    } catch (_: RuntimeException) {
        invalid()
    }

    private fun segment(value: String) = value.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) } ?: invalid()
    private fun invalid(): Nothing = throw CloudError("Vultr: некорректный ответ API.")
    private fun badCursor(): Nothing = throw CloudError("Vultr: недопустимая ссылка пагинации.")

    private companion object {
        const val RETRY_503 = "X-VpnAI-Retry-503"
        val tokenPattern = Regex("[A-Za-z0-9_+-]{1,2048}={0,2}")
        val osVersion = Regex("""^(Ubuntu|Debian)\s+(\d+)(?:\.(\d+))?\b""", RegexOption.IGNORE_CASE)
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val jsonType = "application/json".toMediaType()
        val direct = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(Vultr.CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .connectTimeout(Vultr.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(Vultr.READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(Vultr.WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                // OkHttp's follow-up interceptor retries 503 Retry-After: 0 even when
                // retryOnConnectionFailure is false. Keep all retries under our own budget.
                if (response.code != 503) response else response.newBuilder()
                    .header(RETRY_503, response.header("Retry-After").orEmpty())
                    .removeHeader("Retry-After").build()
            }.build()
    }
}
