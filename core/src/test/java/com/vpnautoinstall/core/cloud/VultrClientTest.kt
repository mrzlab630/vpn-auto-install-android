package com.vpnautoinstall.core.cloud

import com.vpnautoinstall.core.model.SecretString
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class VultrClientTest {
    private val key = SecretString("api-key-not-for-logs")
    private val server = MockWebServer()
    private val waits = mutableListOf<Long>()
    private lateinit var client: VultrClient
    private val order = VultrOrder("ams", "vc2-1c-1gb", 2284, "vpn-one", true)
    private val account = """{"account":{"name":"Test","balance":"-9.90","pending_charges":1.1}}"""

    @Before fun start() {
        server.start()
        client = VultrClient(key, baseUrl = server.url("/v2").toString(), sleeper = { waits.add(it) })
    }

    @After fun close() = server.shutdown()

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun request() = checkNotNull(server.takeRequest(1, TimeUnit.SECONDS))

    private fun page(id: String, next: String = "") = """
        {"instances":[{"id":"$id","label":"vpn","region":"ams","plan":"vc2","status":"pending",
        "tags":["vpnai-test"]}],"meta":{"links":{"next":"$next"}}}
    """.trimIndent()

    @Test fun cursorVariantsPreservePlusAndNeverFollowOtherPaths() {
        enqueue(page("1", "abc+-_=="))
        enqueue(page("2", "?cursor=next%2B%3D&per_page=10"))
        enqueue(page("3", server.url("/v2/other?cursor=end").toString()))
        enqueue(page("4"))
        val instances = client.listInstances()
        assertEquals(listOf("1", "2", "3", "4"), instances.map { it.id })
        assertEquals(listOf("vpnai-test"), instances.first().tags)
        for (cursor in listOf(null, "abc+-_==", "next+=", "end")) {
            val recorded = request()
            assertEquals("Bearer ${key.reveal()}", recorded.getHeader("Authorization"))
            assertEquals("/v2/instances", recorded.requestUrl!!.encodedPath)
            assertEquals(cursor, recorded.requestUrl!!.queryParameter("cursor"))
        }
    }

    @Test fun rejectsOffOriginFragmentsMalformedAndLoopingLinks() {
        for (next in listOf(
            "https://evil.example/?cursor=x", "//evil.example/?cursor=x", "?cursor=a#b",
            "ab.cd", "?cursor=bad%2Fvalue", "?cursor=a&cursor=b", "a".repeat(2049),
        )) {
            val before = server.requestCount
            enqueue(page("1", next))
            assertThrows(CloudError::class.java) { client.listInstances() }
            assertEquals(before + 1, server.requestCount)
        }
        enqueue(page("1", "same"))
        enqueue(page("2", "?cursor=same"))
        assertThrows(CloudError::class.java) { client.listInstances() }
    }

    @Test fun followsNeitherRedirectNorUntrustedTestOrigin() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/other")))
        assertThrows(CloudError::class.java) { client.account() }
        assertEquals(1, server.requestCount)
        listOf("http://api.vultr.com/v2", "https://other.example/v2", "http://localhost.example").forEach {
            assertThrows(CloudError::class.java) { VultrClient(key, baseUrl = it) }
        }
        for (bad in listOf("", " ", "two words", "a\nb", "ключ")) {
            assertThrows(CloudError::class.java) { VultrClient(SecretString(bad)) }
        }
    }

    @Test fun retryAfterIsCappedAndOkHttpDoesNotAddExtra503Attempts() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "999"))
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
        enqueue(account)
        assertEquals(-9.9, client.account().balance, 0.0001)
        assertEquals(listOf(30_000L, 0L), waits)
        assertEquals(3, server.requestCount)
        repeat(3) { enqueue("busy", 429) }
        assertThrows(CloudError::class.java) { client.account() }
        assertEquals(6, server.requestCount)
        assertEquals(4, waits.size)
    }

    @Test fun purchaseNeverRetriesOn503EvenWithRetryAfterZeroOr429OrDisconnect() {
        for (code in listOf(503, 429)) {
            val before = server.requestCount
            server.enqueue(MockResponse().setResponseCode(code).setHeader("Retry-After", "0"))
            assertThrows(CloudError::class.java) { client.createInstance(order, "vpnai-xyz") }
            assertEquals(before + 1, server.requestCount)
        }
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertThrows(CloudError::class.java) { client.createInstance(order, "vpnai-xyz") }
        assertEquals(3, server.requestCount)
        assertTrue(waits.isEmpty())
    }

    @Test fun rateLimitedKeyAndDnsPostsAreNeverReplayed() {
        enqueue("busy", 429)
        assertThrows(CloudError::class.java) { client.registerKey("ssh-ed25519 abcdef") }
        assertEquals("POST", request().method)
        enqueue("""{"records":[]}""")
        enqueue("busy", 429)
        assertThrows(CloudError::class.java) {
            client.upsertDns("example.org", "vpn.example.org", "192.0.2.1")
        }
        assertEquals("GET", request().method)
        assertEquals("POST", request().method)
        assertEquals(3, server.requestCount)
        assertTrue(waits.isEmpty())
    }

    @Test fun reflectedBearerNeverBecomesACursorOrResourcePath() {
        enqueue(page("1", "?cursor=next-${key.reveal()}"))
        val failure = assertThrows(CloudError::class.java) { client.listInstances() }
        assertFalse(failure.stackTraceToString().contains(key.reveal()))
        assertThrows(CloudError::class.java) { client.getInstance(key.reveal()) }
        assertEquals(1, server.requestCount)
        assertEquals("/v2/instances", request().path)
    }

    @Test fun accessControlAndMalformedResponsesNeverEchoSecrets() {
        for (code in listOf(401, 403)) {
            enqueue("raw: ${key.reveal()}", code)
            val error = assertThrows(CloudError::class.java) { client.account() }
            assertTrue(error.message!!.contains("HTTP $code"))
            assertTrue(error.message!!.contains("Vultr Access Control"))
            assertFalse(error.stackTraceToString().contains(key.reveal()))
        }
        enqueue("""{"instances":[{"id":"${key.reveal()}"}]}""")
        val decode = assertThrows(CloudError::class.java) { client.listInstances() }
        assertFalse(decode.stackTraceToString().contains(key.reveal()))
        assertFalse(client.toString().contains(key.reveal()))
    }

    @Test fun creationUsesExplicitBillingDefaultsTagAndSshKey() {
        enqueue("""{"ssh_key":{"id":"key-1"}}""", 201)
        val keyId = client.registerKey("ssh-ed25519 abcdef")
        assertEquals("/v2/ssh-keys", request().path)
        enqueue("""{"instance":{"id":"vps-1","default_password":"not-public"}}""", 202)
        val created = client.createInstance(order, "vpnai-xyz", keyId)
        assertEquals("vps-1", created.instanceId)
        assertEquals("not-public", created.defaultPassword.reveal())
        assertFalse(created.toString().contains("not-public"))
        val recorded = request()
        assertEquals("POST", recorded.method)
        assertEquals("/v2/instances", recorded.path)
        val body = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals(JsonPrimitive("disabled"), body["backups"])
        assertEquals(JsonPrimitive(false), body["ddos_protection"])
        assertEquals(JsonPrimitive(false), body["activation_email"])
        assertEquals(JsonPrimitive(true), body["enable_ipv6"])
        assertEquals(JsonPrimitive(2284), body["os_id"])
        assertEquals(JsonArray(listOf(JsonPrimitive("vpnai-xyz"))), body["tags"])
        assertEquals(JsonArray(listOf(JsonPrimitive("key-1"))), body["sshkey_id"])
    }

    @Test fun dnsSelectsLongestZoneAndCreatesOrUpdatesOnlyRequiredRecords() {
        enqueue("""{"domains":[{"domain":"example.org"},{"domain":"eu.example.org"}]}""")
        val zone = checkNotNull(client.findZone("vpn.eu.example.org"))
        assertEquals("eu.example.org", zone)
        assertEquals("/v2/domains", request().path)
        enqueue("""{"records":[{"type":"A","name":"vpn","id":"7","data":"192.0.2.1"}]}""")
        enqueue("", 204)
        enqueue("{}", 201)
        client.upsertDns(zone, "vpn.eu.example.org", "192.0.2.2", "2001:db8::1")
        assertEquals("/v2/domains/eu.example.org/records", request().path)
        val patch = request()
        assertEquals("PATCH", patch.method)
        assertEquals("/v2/domains/eu.example.org/records/7", patch.path)
        assertEquals(JsonPrimitive("192.0.2.2"), Json.parseToJsonElement(patch.body.readUtf8()).jsonObject["data"])
        val create = request()
        assertEquals("POST", create.method)
        val body = Json.parseToJsonElement(create.body.readUtf8()).jsonObject
        assertEquals(JsonPrimitive("AAAA"), body["type"])
        assertEquals(JsonPrimitive("vpn"), body["name"])
        assertEquals(JsonPrimitive("2001:db8::1"), body["data"])
    }

    @Test fun dnsConflictsAbortBeforeAnyWrite() {
        enqueue("""{"records":[{"type":"CNAME","name":"vpn"}]}""")
        enqueue("""{"records":[{"type":"AAAA","name":"vpn"},{"type":"AAAA","name":"vpn"}]}""")
        repeat(2) {
            assertThrows(CloudError::class.java) {
                client.upsertDns("example.org", "vpn.example.org", "192.0.2.2", "2001:db8::1")
            }
            assertEquals("GET", request().method)
        }
        assertEquals(2, server.requestCount)
    }

    @Test fun regionsPlansAvailabilityAndImagesApplyCommercialAndOsFilters() {
        enqueue("""{"regions":[{"id":"ams","city":"Amsterdam","country":"NL"}]}""")
        assertEquals("ams", client.regions().single().id)
        assertEquals("/v2/regions", request().path)
        fun plan(id: String, price: Double) =
            """{"id":"$id","monthly_cost":$price,"vcpu_count":1,"disk":25,"ram":1024,"bandwidth":1}"""
        val plans = listOf(plan("vhf-2", 12.0), plan("vc2-1", 5.0), plan("vc2-cheap", 2.5),
            plan("vc2-free", 8.0), plan("voc-v6", 10.0), plan("other-1", 8.0))
        enqueue("""{"plans":[${plans.joinToString()}]}""")
        assertEquals(listOf("vc2-1", "vhf-2"), client.plans().map { it.id })
        assertEquals("/v2/plans", request().path)
        enqueue("""{"available_plans":["vc2-1"]}""")
        assertEquals(listOf("vc2-1"), client.availablePlans("ams"))
        assertEquals("/v2/regions/ams/availability", request().path)
        val os = listOf("Debian 10", "Ubuntu 20.04", "Debian 12", "Ubuntu 24.04", "Ubuntu 18.04")
            .mapIndexed { i, name -> """{"id":$i,"name":"$name","arch":"x64","family":"linux"}""" }
        enqueue("""{"os":[${os.joinToString()}]}""")
        assertEquals(listOf(3, 2, 1), client.images().map { it.id })
        assertEquals("/v2/os", request().path)
    }

    @Test fun readyRequiresRequestedAddressesAndDeleteIsIdempotent() {
        enqueue("""{"instance":{"id":"vps","label":"test","plan":"vc2","region":"ams","status":"active",
            "main_ip":"192.0.2.1","power_status":"running","server_status":"ok"}}""")
        val instance = client.getInstance("vps")
        assertTrue(instance.ready(false))
        assertFalse(instance.ready(true))
        enqueue("", 204)
        enqueue("not found", 404)
        assertTrue(client.deleteInstance("vps"))
        assertFalse(client.deleteInstance("vps"))
        assertEquals("GET", request().method)
        repeat(2) { assertEquals("DELETE", request().method) }
    }
}
