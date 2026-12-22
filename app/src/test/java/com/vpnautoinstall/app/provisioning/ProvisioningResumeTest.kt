package com.vpnautoinstall.app.provisioning

import com.vpnautoinstall.app.VaultAccess
import com.vpnautoinstall.app.lock.LockController
import com.vpnautoinstall.app.lock.LockController.ServiceLease
import com.vpnautoinstall.app.provisioning.ProvisionJobState.*
import com.vpnautoinstall.core.cloud.*
import com.vpnautoinstall.core.deploy.ConfigBuilder
import com.vpnautoinstall.core.model.*
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.vault.VaultData
import com.vpnautoinstall.core.vault.VaultRepository
import com.vpnautoinstall.core.vault.VaultStore
import java.net.InetAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProvisioningResumeTest {
    @get:Rule val folder = TemporaryFolder()
    private val lock = LockController { 0L }
    private val original = ProvisionJobEntity(
        accountId = "account", hostname = "vpn-one", region = "ams", plan = "vc2-1c-1gb", osId = 2284,
        enableIpv6 = true, useSshKey = false, protocol = "hysteria2", domain = "vpn.example.org", usesAcme = false,
    )
    private val id = original.jobId
    private val states = mutableListOf<ProvisionJobState>()
    private val store = MemoryStore()
    private val provider = FakeVultr()
    private val runner = FakeDeployment()
    private val repository by lazy { VaultRepository(VaultStore(folder.root, ByteArray(32) { it.toByte() })) }
    private val leases = mutableSetOf<ServiceLease>()
    private val vault = object : VaultAccess {
        override suspend fun <T> withVault(lease: ServiceLease?, operation: (VaultRepository) -> T): T {
            lock.requireAccess(lease)
            leases.add(checkNotNull(lease))
            return operation(repository)
        }
    }
    private var resolved = emptyList<InetAddress>()
    private val job get() = store.rows.value.single()
    private val server get() = repository.load().servers.single()

    private fun coordinator() = ProvisioningCoordinator(
        lock, store, vault, runner, apiFactory = { _, _ -> provider }, pause = {}, resolve = { resolved },
    )

    @Before fun init() = runBlocking {
        lock.onAuthenticationSucceeded()
        repository.save(VaultData(vultrAccounts = listOf(VultrAccount("account", "test", SecretString("api-secret")))))
        store.insert(original)
    }

    private fun assertReleased() {
        assertTrue(leases.isNotEmpty())
        leases.forEach { lease -> assertThrows(IllegalStateException::class.java) { lock.requireAccess(lease) } }
    }

    @Test fun crashAfterAcceptedPostBeforeCheckpointReconcilesAndNeverBuysAgain() = runBlocking {
        provider.dieAfterCreate = true
        try {
            coordinator().startOrResume(id)
            fail("expected process death")
        } catch (_: ProcessDeath) {
            assertEquals(PURCHASING, job.state)
            assertNull(job.instanceId)
            assertTrue(job.purchaseAttempted)
            assertReleased()
        }
        coordinator().startOrResume(id)
        assertEquals(listOf("LIST", "POST", "LIST", "GET"), provider.calls)
        assertEquals(DONE, job.state)
        assertEquals("instance", job.instanceId)
        assertEquals("192.0.2.1", server.host)
        assertEquals("password-secret", server.sshPassword?.reveal())
        assertFalse(server.cloud!!.provisioning)
        assertFalse(job.toString().contains("password-secret"))
        assertFalse(job.toString().contains("api-secret"))
        assertReleased()
    }

    @Test fun deathBetweenVaultAndRoomPreservesCredentialsWhenListHasNoPassword() = runBlocking {
        store.dieBefore = INSTANCE_PERSISTED
        try {
            coordinator().startOrResume(id)
            fail("expected process death")
        } catch (_: ProcessDeath) {
            assertEquals(PURCHASING, job.state)
            assertEquals("instance", server.cloud!!.instanceId)
            assertEquals("password-secret", server.sshPassword?.reveal())
            assertTrue(server.cloud!!.provisioning)
        }
        provider.instances = listOf(provider.ready.copy(defaultPassword = null))
        coordinator().startOrResume(id)
        assertEquals(DONE, job.state)
        assertEquals("password-secret", server.sshPassword?.reveal())
        assertEquals(1, provider.calls.count { it == "POST" })
        assertReleased()
    }

    @Test fun staleListAfterAmbiguousPostFailsClosedThenReconciles() = runBlocking {
        provider.dieAfterCreate = true
        try {
            coordinator().startOrResume(id)
            fail("expected process death")
        } catch (_: ProcessDeath) {
            provider.instances = emptyList()
        }
        coordinator().startOrResume(id)
        assertEquals(FAILED, job.state)
        assertEquals(PURCHASING, job.resumeState)
        assertEquals(listOf("LIST", "POST", "LIST"), provider.calls)
        provider.instances = listOf(provider.ready.copy(label = job.jobTag, tags = emptyList()))
        coordinator().startOrResume(id)
        assertEquals(DONE, job.state)
        assertEquals(1, provider.calls.count { it == "POST" })
        assertReleased()
    }

    @Test fun restartBeforePostAlwaysListsAndCheckpointsPriorToPoll() = runBlocking {
        store.update(job.copy(state = PURCHASING, useSshKey = true))
        provider.waitOnce = true
        coordinator().startOrResume(id)
        assertEquals(listOf("LIST", "KEY", "POST", "GET", "GET"), provider.calls)
        assertEquals(listOf(CREATED, PURCHASING, INSTANCE_PERSISTED, POLLING, SSH_WAIT, DEPLOYING, DONE),
            states.distinct())
        assertTrue(server.sshPrivateKey!!.reveal().startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertEquals("2001:db8::1", job.ipv6)
        assertReleased()
    }

    @Test fun duplicateConcurrentAndTerminalStartsAreNoOpsAndLeaseSurvivesLock() = runBlocking {
        val coordinator = coordinator()
        val entered = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        runner.duringDeploy = { lease ->
            entered.complete(Unit)
            proceed.await()
            lock.requireAccess(lease)
        }
        val running = launch { coordinator.startOrResume(id) }
        entered.await()
        assertTrue(id in coordinator.active.value)
        coordinator.startOrResume(id)
        lock.lockNow()
        proceed.complete(Unit)
        running.join()
        assertTrue(lock.isLocked.value)
        assertEquals(DONE, job.state)
        assertReleased()
        lock.onAuthenticationSucceeded()
        coordinator.startOrResume(id)
        store.update(original.copy(state = CANCELLED))
        coordinator.startOrResume(id)
        assertEquals(1, runner.deployments)
        assertEquals(listOf("LIST", "POST", "GET"), provider.calls)
    }

    @Test fun timeoutDuringPollLeavesLastCheckpointAndResumesWithoutListingOrBuying() = runBlocking {
        provider.interruptPoll = true
        try {
            coordinator().startOrResume(id)
            fail("expected cancellation")
        } catch (_: CancellationException) {
            assertEquals(POLLING, job.state)
            assertEquals("instance", job.instanceId)
            assertReleased()
        }
        coordinator().startOrResume(id)
        assertEquals(DONE, job.state)
        assertEquals(listOf("LIST", "POST", "GET", "GET"), provider.calls)
        assertReleased()
    }

    @Test fun acmePausesUntilManualRecordsMatchThenRequiresExactSshApproval() = runBlocking {
        store.update(job.copy(usesAcme = true, acmeEmail = "test@example.org"))
        val coordinator = coordinator()
        coordinator.startOrResume(id)
        assertEquals(DNS_WAIT, job.state)
        assertReleased()
        coordinator.confirmDnsAndContinue(id, false)
        assertEquals(DNS_WAIT, job.state)
        assertNotNull(job.error)
        resolved = listOf(InetAddress.getByName(job.ipv4), InetAddress.getByName(job.ipv6))
        runner.requirePin = true
        coordinator.confirmDnsAndContinue(id, false)
        assertEquals(SSH_WAIT, job.state)
        assertTrue(job.dnsConfirmed)
        assertEquals("SHA256:pin", job.pendingFingerprint)
        coordinator.approveSshAndContinue(id, "wrong")
        assertEquals(0, runner.deployments)
        coordinator.approveSshAndContinue(id, "SHA256:pin")
        assertEquals(DONE, job.state)
        assertEquals(1, runner.deployments)
        assertReleased()
    }

    @Test fun existingInstanceSkipsPurchaseAndAutoDnsRunsExactlyOnce() = runBlocking {
        store.update(job.copy(instanceId = "instance", state = INSTANCE_PERSISTED, usesAcme = true,
            acmeEmail = "test@example.org"))
        provider.expectCheckpoint = false
        coordinator().startOrResume(id)
        assertEquals(DNS_WAIT, job.state)
        coordinator().confirmDnsAndContinue(id, true)
        coordinator().confirmDnsAndContinue(id, true)
        assertEquals(listOf("GET", "ZONE", "UPSERT"), provider.calls)
        assertEquals(DONE, job.state)
        assertReleased()
    }

    @Test fun failureIsRedactedAndReleasesLease() = runBlocking {
        runner.duringDeploy = { error("api-secret password-secret") }
        coordinator().startOrResume(id)
        assertEquals(FAILED, job.state)
        assertEquals(DEPLOYING, job.resumeState)
        assertFalse(job.toString().contains("secret"))
        assertReleased()
    }

    @Test fun ambiguousTagStopsBeforeAnyPurchaseOrDeployment() = runBlocking {
        provider.instances = listOf(provider.ready, provider.ready.copy(id = "other"))
        coordinator().startOrResume(id)
        assertEquals(FAILED, job.state)
        assertEquals(listOf("LIST"), provider.calls)
        assertEquals(0, runner.deployments)
        assertReleased()
    }

    @Test fun preparedDeploymentCredentialsRoundTripOnlyInEncryptedVault() {
        for (kind in VpnProtocol.entries) {
            val settings = original.settings().copy(
                protocol = kind.id, realityDest = "donor.example.org", acmeEmail = "test@example.org",
            )
            val bundle = ConfigBuilder.build(settings)
            repository.save(repository.load().copy(installBundles = mapOf(id to bundle)))
            val restored = repository.load().installBundles.getValue(id)
            assertEquals(kind, restored.protocol)
            assertEquals(bundle.config, restored.config)
            assertEquals(bundle.clients, restored.clients)
            assertEquals(bundle.indexHtml, restored.indexHtml)
            val credential = restored.clients.values.single().reveal()
            assertFalse(repository.load().toString().contains(credential))
            assertFalse(folder.root.resolve("vault.vlt").readBytes().decodeToString().contains(credential))
        }
    }

    private class ProcessDeath : Error()

    private inner class MemoryStore : JobStore {
        val rows = MutableStateFlow<List<ProvisionJobEntity>>(emptyList())
        var dieBefore: ProvisionJobState? = null
        override suspend fun insert(job: ProvisionJobEntity) {
            check(rows.value.isEmpty())
            update(job)
        }

        override suspend fun update(job: ProvisionJobEntity) {
            if (job.state == dieBefore) {
                dieBefore = null
                throw ProcessDeath()
            }
            states.add(job.state)
            rows.value = listOf(job)
        }

        override suspend fun get(jobId: String) = rows.value.singleOrNull { it.jobId == jobId }
        override fun observeAll() = rows
    }

    private inner class FakeDeployment : DeploymentRunner {
        var deployments = 0
        var requirePin = false
        var duringDeploy: suspend (ServiceLease) -> Unit = {}
        override suspend fun awaitSsh(job: ProvisionJobEntity, lease: ServiceLease) {
            assertEquals(SSH_WAIT, job.state)
            lock.requireAccess(lease)
            if (requirePin && job.approvedFingerprint != "SHA256:pin") {
                throw HostKeyVerificationException(job.ipv4, 22, "ed25519", "SHA256:pin")
            }
        }

        override suspend fun deploy(job: ProvisionJobEntity, lease: ServiceLease, onLog: (String) -> Unit) {
            assertEquals(DEPLOYING, job.state)
            lock.requireAccess(lease)
            deployments++
            duringDeploy(lease)
        }
    }

    private inner class FakeVultr : VultrApi {
        val calls = mutableListOf<String>()
        val ready = VultrInstance(
            "instance", original.hostname, "ams", original.plan, "active", "192.0.2.1", "running", "ok",
            SecretString("password-secret"), tags = listOf(original.jobTag), ipv6 = "2001:db8::1",
        )
        var instances = emptyList<VultrInstance>()
        var dieAfterCreate = false
        var waitOnce = false
        var interruptPoll = false
        var expectCheckpoint = true

        override fun listInstances(): List<VultrInstance> {
            assertEquals(PURCHASING, job.state)
            assertEquals("vpnai-$id", job.jobTag)
            calls.add("LIST")
            return instances
        }

        override fun createInstance(order: VultrOrder, jobTag: String, keyId: String): CreatedInstance {
            assertEquals(original.jobTag, jobTag)
            assertTrue(job.purchaseAttempted)
            assertEquals(PURCHASING, job.state)
            if (job.useSshKey) {
                assertEquals("ssh-key", keyId)
                assertNotNull(server.sshPrivateKey)
            }
            calls.add("POST")
            instances = listOf(ready)
            if (dieAfterCreate) throw ProcessDeath()
            return CreatedInstance("instance", SecretString("password-secret"))
        }

        override fun getInstance(instanceId: String): VultrInstance {
            assertEquals(POLLING, job.state)
            assertEquals("instance", job.instanceId)
            if (expectCheckpoint) {
                assertTrue(server.cloud!!.provisioning)
                assertEquals("password-secret", server.sshPassword?.reveal())
            }
            calls.add("GET")
            if (interruptPoll) {
                interruptPoll = false
                throw CancellationException("timeout")
            }
            if (waitOnce) {
                waitOnce = false
                return ready.copy(ipv6 = "")
            }
            return instances.firstOrNull() ?: ready
        }

        override fun registerKey(publicKey: String): String {
            assertTrue(publicKey.startsWith("ssh-ed25519 "))
            calls.add("KEY")
            return "ssh-key"
        }

        override fun findZone(domain: String): String {
            calls.add("ZONE")
            return "example.org"
        }

        override fun upsertDns(zone: String, domain: String, ipv4: String, ipv6: String) {
            assertEquals("example.org", zone)
            assertEquals(ready.mainIp, ipv4)
            assertEquals(ready.ipv6, ipv6)
            calls.add("UPSERT")
        }

        override fun account(): AccountInfo = error("unexpected")
        override fun regions(): List<VultrRegion> = error("unexpected")
        override fun plans(): List<VultrPlan> = error("unexpected")
        override fun availablePlans(regionId: String): List<String> = error("unexpected")
        override fun images(): List<VultrOs> = error("unexpected")
        override fun deleteInstance(instanceId: String): Boolean = error("unexpected")
    }
}
