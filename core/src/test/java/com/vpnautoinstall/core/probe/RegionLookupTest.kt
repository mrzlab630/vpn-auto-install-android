package com.vpnautoinstall.core.probe

import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class RegionLookupTest {
    private val sockets = object : DirectSocketProvider {
        override fun resolveAll(host: String): Array<InetAddress> {
            assertEquals("vpn.example.com", host)
            return arrayOf(InetAddress.getByName("10.0.0.1"), InetAddress.getByName("8.8.8.8"))
        }
    }

    @Test fun flagsAndDatacenterFallback() {
        assertEquals("🇮🇳", RegionCatalog.flagForCountry("IN"))
        assertEquals("🇳🇱", RegionCatalog.flagForCountry("nl"))
        assertEquals("🇩🇪", RegionCatalog.flagForVultrRegion("FRA"))
        for (invalid in listOf(null, "ZZ", "ß", "A1", "i", "IN ", "ıN", "USA")) {
            assertEquals("", RegionCatalog.flagForCountry(invalid))
        }
        val bom = checkNotNull(RegionCatalog.vultrLocation("bom"))
        assertEquals("IN", bom.countryCode)
        assertEquals("Mumbai", bom.city)
        assertEquals("🇮🇳 India, Mumbai · Vultr (BOM)", RegionCatalog.fallbackGeoRegion("8.8.8.8", "bom")?.summaryLine)
        assertNull(RegionCatalog.fallbackGeoRegion("", "unknown"))
    }

    @Test fun flagAndDatacenterCasingIgnoreTurkishLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("🇮🇳", RegionCatalog.flagForCountry("in"))
            assertEquals("🇯🇵", RegionCatalog.flagForVultrRegion("ITM"))
            assertEquals("ICN", RegionCatalog.fallbackGeoRegion("", "icn")?.datacenter)
        } finally {
            Locale.setDefault(original)
        }
    }

    private val requests = mutableListOf<Request>()

    private fun lookupWith(respond: (Request) -> Pair<Int, String>): IpGeoLookup {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val (code, json) = respond(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .message("test").body(json.toResponseBody()).build()
        }.build()
        return IpGeoLookup("https://primary.test/".toHttpUrl(), "https://secondary.test/".toHttpUrl(), client)
    }

    @Test fun primaryUsesOnlyPublicAddressAndExtractsOrganization() {
        val lookup = lookupWith {
            200 to """{"success":true,"country_code":"IN","country":"India","city":"Mumbai","connection":{"org":"Example"}}"""
        }
        val result = checkNotNull(lookup.lookup("vpn.example.com", sockets, "bom"))
        assertEquals("🇮🇳 India, Mumbai · Vultr (BOM) · Example", result.summaryLine)
        assertEquals("8.8.8.8", result.ip)
        val request = requests.single()
        assertEquals("/8.8.8.8", request.url.encodedPath)
        assertNull(request.header("Authorization"))
        assertNull(request.header("Cookie"))
    }

    @Test fun secondaryParsesIpapiAfterProviderError() {
        val lookup = lookupWith { request ->
            if (request.url.host == "primary.test") 200 to """{"success":false}"""
            else 200 to """{"country":"DE","country_name":"Germany","city":"Frankfurt","org":"Example GmbH"}"""
        }
        val result = checkNotNull(lookup.lookup("1.1.1.1", sockets))
        assertEquals("🇩🇪 Germany, Frankfurt · Example GmbH", result.summaryLine)
        assertEquals(listOf("/1.1.1.1", "/1.1.1.1/json/"), requests.map { it.url.encodedPath })
    }

    @Test fun skipsPrivateOrInvalidAddresses() {
        val lookup = lookupWith { error("Unexpected request") }
        for (host in listOf("", "not an ip", "localhost", "999.1.2.3", "0.0.0.0", "127.0.0.1", "10.1.1.1",
            "192.168.1.1", "172.16.0.1", "100.64.1.1", "169.254.1.1", "224.1.2.3", "fc00::1", "::1",
            "192.0.2.1", "2001:db8::1", "fe80::1", "ff02::1", "::ffff:127.0.0.1", "https://vpn.example.com",
            ":::", "[:::]", "2001::1::2", "2001:abcd:12345::1")
        ) assertNull(host, lookup.lookup(host, sockets))
        assertTrue(requests.isEmpty())
    }

    @Test fun acceptsPublicIpv6LiteralsWithOrWithoutBrackets() {
        val lookup = lookupWith { 200 to """{"country_code":"DE"}""" }
        val ip = "2606:4700:4700::1111"
        val plain = checkNotNull(lookup.lookup(ip, sockets))
        assertEquals(plain, lookup.lookup("[$ip]", sockets))
        assertEquals(2, requests.size)
    }

    @Test fun oversizedAndFailedRequestsUseOnlyLocalFallback() {
        val lookup = lookupWith {
            if (it.url.host == "primary.test") 200 to ("""{"country_code":"IN"}""" + " ".repeat(8192))
            else 429 to ""
        }
        assertEquals("🇳🇱", lookup.lookup("8.8.8.8", sockets, "ams")?.flag)
        assertEquals(2, requests.size)
    }

    @Test fun timeoutDoesNotThrow() {
        val lookup = lookupWith { throw SocketTimeoutException() }
        assertNull(lookup.lookup("8.8.8.8", sockets))
        assertEquals("BOM", lookup.lookup("8.8.8.8", sockets, "bom")?.datacenter)
    }

    @Test fun cancellationDuringDnsOrProviderDoesNotBecomeFallback() {
        val lookup = lookupWith { throw CancellationException() }
        val interrupted = object : DirectSocketProvider {
            override fun resolveAll(host: String): Array<InetAddress> = throw InterruptedException()
        }
        assertThrows(InterruptedException::class.java) { lookup.lookup("vpn.example.com", interrupted, "ams") }
        assertTrue(requests.isEmpty())
        assertThrows(CancellationException::class.java) { lookup.lookup("8.8.8.8", sockets, "ams") }
        assertEquals(1, requests.size)
    }

    @Test fun unknownLengthBodiesAreBoundedAfterDecoding() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val size = if (request.url.host == "primary.test") 8193 else 8192
            val content = """{"country_code":"DE"}""".padEnd(size)
            val body = object : okhttp3.ResponseBody() {
                private val buffer = okio.Buffer().writeUtf8(content)
                override fun contentType() = null
                override fun contentLength() = -1L
                override fun source() = buffer
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("test").body(body).build()
        }.build()
        val lookup = IpGeoLookup("https://primary.test/".toHttpUrl(), "https://secondary.test/".toHttpUrl(), client)
        assertEquals("DE", lookup.lookup("8.8.8.8", sockets)?.countryCode)
        assertEquals(2, requests.size)
    }
}
