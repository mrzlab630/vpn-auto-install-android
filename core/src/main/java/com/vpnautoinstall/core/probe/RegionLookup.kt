package com.vpnautoinstall.core.probe

import com.vpnautoinstall.core.config.CoreConfig.Probe
import com.vpnautoinstall.core.model.GeoRegion
import com.vpnautoinstall.core.model.validIpv4
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import java.net.InetAddress
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

val GeoRegion.flag: String get() = RegionCatalog.flagForCountry(countryCode)

val GeoRegion.summaryLine: String
    get() {
        val place = listOf(country.ifBlank { countryCode }, city).filter(String::isNotBlank).joinToString(", ")
        val location = listOf(flag, place).filter(String::isNotBlank).joinToString(" ")
        val center = if (datacenter.isBlank()) "" else "Vultr ($datacenter)"
        return listOf(location, center, isp).filter(String::isNotBlank).joinToString(" · ")
    }

object RegionCatalog {
    private val countries = Locale.getISOCountries().toSet()

    fun flagForCountry(countryCode: String?): String {
        if (countryCode == null || countryCode.length != 2 ||
            countryCode.any { it !in 'A'..'Z' && it !in 'a'..'z' }
        ) return ""
        val code = countryCode.uppercase(Locale.ROOT)
        if (code !in countries) return ""
        return buildString { for (letter in code) appendCodePoint(0x1F1E6 + (letter - 'A')) }
    }

    data class VultrLocation(val code: String, val city: String, val countryCode: String, val country: String)

    private val locations = listOf(
        VultrLocation("bom", "Mumbai", "IN", "India"),
        VultrLocation("blr", "Bangalore", "IN", "India"),
        VultrLocation("del", "Delhi NCR", "IN", "India"),
        VultrLocation("ams", "Amsterdam", "NL", "Netherlands"),
        VultrLocation("fra", "Frankfurt", "DE", "Germany"),
        VultrLocation("lhr", "London", "GB", "United Kingdom"),
        VultrLocation("man", "Manchester", "GB", "United Kingdom"),
        VultrLocation("cdg", "Paris", "FR", "France"),
        VultrLocation("waw", "Warsaw", "PL", "Poland"),
        VultrLocation("sto", "Stockholm", "SE", "Sweden"),
        VultrLocation("mad", "Madrid", "ES", "Spain"),
        VultrLocation("sgp", "Singapore", "SG", "Singapore"),
        VultrLocation("nrt", "Tokyo", "JP", "Japan"),
        VultrLocation("itm", "Osaka", "JP", "Japan"),
        VultrLocation("icn", "Seoul", "KR", "South Korea"),
        VultrLocation("syd", "Sydney", "AU", "Australia"),
        VultrLocation("mel", "Melbourne", "AU", "Australia"),
        VultrLocation("yto", "Toronto", "CA", "Canada"),
        VultrLocation("ewr", "New Jersey", "US", "United States"),
        VultrLocation("ord", "Chicago", "US", "United States"),
        VultrLocation("dfw", "Dallas", "US", "United States"),
        VultrLocation("sea", "Seattle", "US", "United States"),
        VultrLocation("lax", "Los Angeles", "US", "United States"),
        VultrLocation("sjc", "Silicon Valley", "US", "United States"),
        VultrLocation("atl", "Atlanta", "US", "United States"),
        VultrLocation("mia", "Miami", "US", "United States"),
        VultrLocation("hnl", "Honolulu", "US", "United States"),
        VultrLocation("sao", "São Paulo", "BR", "Brazil"),
        VultrLocation("mex", "Mexico City", "MX", "Mexico"),
        VultrLocation("scl", "Santiago", "CL", "Chile"),
        VultrLocation("jnb", "Johannesburg", "ZA", "South Africa"),
        VultrLocation("tlv", "Tel Aviv", "IL", "Israel"),
    ).associateBy { it.code }

    fun vultrLocation(regionId: String?) = locations[regionId?.lowercase(Locale.ROOT)]

    fun flagForVultrRegion(regionId: String?) = flagForCountry(vultrLocation(regionId)?.countryCode)

    fun fallbackGeoRegion(ip: String, datacenter: String?): GeoRegion? = vultrLocation(datacenter)?.let {
        GeoRegion(ip, it.countryCode, it.country, it.city, datacenter = it.code.uppercase(Locale.ROOT))
    }
}

/** Only a numeric public address goes to the providers, never a hostname or vault data. */
class IpGeoLookup internal constructor(
    private val primary: HttpUrl,
    private val fallback: HttpUrl,
    client: OkHttpClient = OkHttpClient(),
) {
    constructor() : this("https://ipwho.is/".toHttpUrl(), "https://ipapi.co/".toHttpUrl())

    private val http = client.newBuilder()
        .connectTimeout(Probe.GEOIP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(Probe.GEOIP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(Probe.GEOIP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .proxy(Proxy.NO_PROXY)
        .cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    fun lookup(host: String, directSockets: DirectSocketProvider, datacenter: String? = null): GeoRegion? {
        val ip = attempt { publicAddress(host, directSockets)?.hostAddress }
        if (ip == null) return RegionCatalog.fallbackGeoRegion("", datacenter)
        val region = query(primary, ip, false) ?: query(fallback, ip, true)
        return region?.copy(datacenter = datacenter?.uppercase(Locale.ROOT).orEmpty())
            ?: RegionCatalog.fallbackGeoRegion(ip, datacenter)
    }

    private fun publicAddress(host: String, sockets: DirectSocketProvider): InetAddress? {
        val raw = host.removeSurrounding("[", "]")
        return when {
            validIpv4(raw) -> InetAddress.getByName(raw).takeIf { it.isPublic() }
            ':' in raw && raw.all { it in "0123456789abcdefABCDEF:." } -> {
                // Parse the bracketed literal locally; never send malformed IPv6 to a resolver.
                val literal = "https://[$raw]/".toHttpUrlOrNull()?.host ?: return null
                InetAddress.getByName(literal).takeIf { it.isPublic() }
            }
            host.length <= 253 && host.matches(DOMAIN) -> sockets.resolveAll(host).firstOrNull { it.isPublic() }
            else -> null
        }
    }

    private fun InetAddress.isPublic(): Boolean {
        if (isAnyLocalAddress || isLoopbackAddress || isSiteLocalAddress || isLinkLocalAddress || isMulticastAddress) {
            return false
        }
        val bytes = address
        val first = bytes[0].toInt() and 255
        val second = bytes[1].toInt() and 255
        val third = bytes[2].toInt() and 255
        if (bytes.size == 16) {
            // Global unicast only; exclude the documentation prefix 2001:db8::/32.
            val documentation = first == 0x20 && second == 1 && third == 0x0d && bytes[3] == 0xb8.toByte()
            return first in 0x20..0x3f && !documentation
        }
        // Exclude carrier NAT, benchmark and documentation ranges too.
        return first in 1..223 && !(first == 100 && second in 64..127) &&
            !(first == 198 && second in 18..19) &&
            !(first == 192 && second == 0 && third == 2) &&
            !(first == 198 && second == 51 && third == 100) &&
            !(first == 203 && second == 0 && third == 113)
    }

    // DNS and provider errors are best-effort; cancellation must not start another request.
    private inline fun <T> attempt(block: () -> T): T? {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        return runCatchingNonCancellation(block).getOrElse {
            if (it is InterruptedException) throw it
            null
        }
    }

    private fun query(base: HttpUrl, ip: String, ipapi: Boolean): GeoRegion? =
        attempt {
            val url = base.newBuilder().addPathSegment(ip)
            if (ipapi) url.addPathSegments("json/")
            val request = Request.Builder().url(url.build()).build()
            http.newCall(request).execute().use { response ->
                val body = response.body ?: return null
                if (!response.isSuccessful || body.contentLength() > Probe.GEOIP_MAX_BYTES) return null
                val source = body.source()
                if (source.request(Probe.GEOIP_MAX_BYTES + 1)) return null
                val json = Json.parseToJsonElement(source.readUtf8()).jsonObject
                if ((json["success"] as? JsonPrimitive)?.booleanOrNull == false ||
                    (json["error"] as? JsonPrimitive)?.booleanOrNull == true
                ) return null
                val code = json.field("country_code").ifEmpty { if (ipapi) json.field("country") else "" }
                if (RegionCatalog.flagForCountry(code).isEmpty()) return null
                val connection = json["connection"] as? JsonObject
                val org = connection?.field("org").orEmpty().ifBlank { connection?.field("isp").orEmpty() }
                GeoRegion(
                    ip, code.uppercase(Locale.ROOT), json.field(if (ipapi) "country_name" else "country"),
                    json.field("city"), org.ifBlank { json.field("org") },
                )
            }
        }

    private fun JsonObject.field(name: String): String =
        (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.takeIf { it.length <= 120 && it.none(Char::isISOControl) }.orEmpty()

    private companion object {
        val DOMAIN = Regex("""(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+[a-zA-Z]{2,63}\.?""")
    }
}
