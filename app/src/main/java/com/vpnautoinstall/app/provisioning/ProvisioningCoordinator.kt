package com.vpnautoinstall.app.provisioning

import com.vpnautoinstall.app.VaultAccess
import com.vpnautoinstall.app.config.AppConfig.Provisioning
import com.vpnautoinstall.app.lock.LockController
import com.vpnautoinstall.app.lock.LockController.ServiceLease
import com.vpnautoinstall.app.provisioning.ProvisionJobState.*
import com.vpnautoinstall.core.cloud.CloudError
import com.vpnautoinstall.core.cloud.CreatedInstance
import com.vpnautoinstall.core.cloud.VultrApi
import com.vpnautoinstall.core.cloud.VultrClient
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.crypto.Ed25519Keys
import com.vpnautoinstall.core.deploy.SettingsValidator
import com.vpnautoinstall.core.model.CloudMeta
import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VultrAccount
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.ssh.InstallError
import java.net.InetAddress
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

class ProvisioningCoordinator(
    private val lock: LockController,
    private val jobs: JobStore,
    private val vault: VaultAccess,
    private val deployment: DeploymentRunner,
    private val apiFactory: (VultrAccount, ProxyConfig?) -> VultrApi = { account, proxy ->
        VultrClient(account.apiKey, proxy)
    },
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
) {
    private val running = MutableStateFlow<Set<String>>(emptySet())
    val active = running.asStateFlow()
    private val output = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val logs = output.asStateFlow()

    suspend fun startOrResume(jobId: String) = execute(jobId)

    suspend fun confirmDnsAndContinue(jobId: String, autoVultrDns: Boolean) =
        execute(jobId, autoDns = autoVultrDns)

    suspend fun approveSshAndContinue(jobId: String, fingerprint: String) =
        execute(jobId, fingerprint = fingerprint)

    // Cancelling a paused job never deletes the VPS or reverses a provider charge.
    suspend fun cancel(jobId: String) = exclusive(jobId) {
        val job = jobs.get(jobId) ?: return@exclusive
        if (job.state != DONE && job.state != CANCELLED) {
            jobs.update(job.copy(state = CANCELLED, error = null, resumeState = null))
        }
    }

    private suspend fun exclusive(jobId: String, block: suspend (ServiceLease) -> Unit) {
        synchronized(running) {
            if (jobId in running.value) return
            running.value += jobId
        }
        try {
            lock.acquireServiceLease().use { lease -> withContext(Dispatchers.IO) { block(lease) } }
        } finally {
            synchronized(running) { running.value -= jobId }
        }
    }

    private suspend fun execute(jobId: String, autoDns: Boolean? = null, fingerprint: String? = null) =
        exclusive(jobId) { lease ->
            var job = jobs.get(jobId) ?: return@exclusive
            if (job.state == DONE || job.state == CANCELLED) return@exclusive
            if (autoDns != null && job.state != DNS_WAIT) return@exclusive
            if (fingerprint != null && (job.state != SSH_WAIT || fingerprint != job.pendingFingerprint)) {
                return@exclusive
            }

            suspend fun checkpoint(next: ProvisionJobEntity) {
                jobs.update(next)
                job = next
                append(jobId, next.progress())
            }

            try {
                if (job.state == FAILED) {
                    checkpoint(job.copy(state = checkNotNull(job.resumeState), resumeState = null, error = null))
                }
                SettingsValidator.validate(job.settings())
                if (job.state == CREATED) checkpoint(job.copy(state = PURCHASING))
                val api = vault.withVault(lease) { repository ->
                    val data = repository.load()
                    val account = data.vultrAccounts.singleOrNull { it.id == job.accountId }
                        ?: throw CloudError("Аккаунт Vultr не найден в хранилище.")
                    apiFactory(account, data.proxy)
                }

                if (job.state == PURCHASING) {
                    val known = job.instanceId
                    val instance = if (known != null) CreatedInstance(known, SecretString("")) else {
                        // This GET is mandatory even on the first attempt and after a lost response.
                        val matches = runInterruptible { api.listInstances() }
                            .filter { job.jobTag in it.tags || it.label == job.jobTag }
                        if (matches.size > 1) throw CloudError("Несколько VPS с меткой заказа. Проверьте Vultr.")
                        val found = matches.singleOrNull()
                        val saved = vault.withVault(lease) { repository ->
                            repository.load().servers.singleOrNull { it.id == jobId }
                                ?.cloud?.instanceId?.takeIf { it.isNotBlank() }
                        }
                        if (found != null && saved != null && found.id != saved) {
                            throw CloudError("Метка заказа указывает на другой VPS. Проверьте Vultr.")
                        }
                        when {
                            found != null -> CreatedInstance(found.id, found.defaultPassword ?: SecretString(""))
                            saved != null -> CreatedInstance(saved, SecretString(""))
                            // A timed-out POST can be invisible to the list API for a while.
                            // Do not turn eventual consistency into a second purchase.
                            job.purchaseAttempted -> throw CloudError(
                                "Заказ отправлялся, но VPS пока не виден. Проверьте Vultr и повторите сверку.",
                            )
                            else -> {
                                if (job.useSshKey && job.keyId.isEmpty()) {
                                    val keys = Ed25519Keys.generateKeyPair()
                                    val pem = try {
                                        Ed25519Keys.openSshPrivateKey(keys.privateKey)
                                    } finally {
                                        keys.privateKey.fill(0)
                                    }
                                    val keyId = runInterruptible {
                                        api.registerKey(Ed25519Keys.openSshPublicKey(keys.publicKey))
                                    }
                                    saveServer(job, lease, privateKey = pem)
                                    checkpoint(job.copy(keyId = keyId))
                                }
                                checkpoint(job.copy(purchaseAttempted = true))
                                currentCoroutineContext().ensureActive()
                                api.createInstance(job.order(), job.jobTag, job.keyId)
                            }
                        }
                    }
                    // Commit credentials first. A crash between stores re-enters reconciliation
                    // and merges the saved password, even if GET no longer returns it.
                    withContext(NonCancellable) {
                        val purchased = job.copy(instanceId = instance.instanceId, state = INSTANCE_PERSISTED)
                        saveServer(purchased, lease, password = instance.defaultPassword)
                        checkpoint(purchased)
                    }
                }
                if (job.state == INSTANCE_PERSISTED) checkpoint(job.copy(state = POLLING))
                if (job.state == POLLING) {
                    val server = poll(api, job)
                    val ready = job.copy(
                        ipv4 = server.mainIp,
                        ipv6 = if (job.enableIpv6) server.ipv6 else "",
                        state = if (job.usesAcme && !job.dnsConfirmed) DNS_WAIT else SSH_WAIT,
                    )
                    saveServer(ready, lease, password = server.defaultPassword)
                    checkpoint(ready)
                }
                if (job.state == DNS_WAIT) {
                    if (!job.dnsConfirmed) {
                        if (autoDns == null) return@exclusive
                        runInterruptible { confirmDns(api, job, autoDns) }
                    }
                    checkpoint(job.copy(state = SSH_WAIT, dnsConfirmed = true, error = null))
                }
                if (job.state == SSH_WAIT) {
                    if (job.pendingFingerprint != null) {
                        if (fingerprint == null) return@exclusive
                        checkpoint(job.copy(pendingFingerprint = null, approvedFingerprint = fingerprint))
                    }
                    deployment.awaitSsh(job, lease)
                    checkpoint(job.copy(state = DEPLOYING))
                }
                if (job.state == DEPLOYING) {
                    deployment.deploy(job, lease) { append(jobId, it) }
                    checkpoint(job.copy(state = DONE))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                when {
                    error is HostKeyVerificationException && error.expectedFingerprint == null &&
                        job.state == SSH_WAIT && job.approvedFingerprint == null ->
                        checkpoint(job.copy(pendingFingerprint = error.actualFingerprint))
                    job.state == DNS_WAIT -> checkpoint(job.copy(error = safeMessage(error)))
                    else -> checkpoint(job.copy(state = FAILED, resumeState = job.state, error = safeMessage(error)))
                }
            }
        }

    private suspend fun saveServer(
        job: ProvisionJobEntity,
        lease: ServiceLease,
        password: SecretString? = null,
        privateKey: SecretString? = null,
    ) = vault.withVault(lease) { repository ->
        val snapshot = repository.load()
        val previous = snapshot.servers.singleOrNull { it.id == job.jobId }
        val sibling = snapshot.servers.firstOrNull {
            job.instanceId != null && it.cloud?.instanceId == job.instanceId &&
                it.cloud?.accountId == job.accountId && it.cloud?.provider == "vultr"
        }
        val record = (previous ?: ServerRecord(job.jobId, job.hostname, job.ipv4)).copy(
            host = job.ipv4,
            sshPort = previous?.sshPort ?: sibling?.sshPort ?: Ssh.DEFAULT_PORT,
            sshUser = previous?.sshUser ?: sibling?.sshUser ?: "root",
            sshPassword = previous?.sshPassword ?: sibling?.sshPassword ?: password?.takeUnless { it.isEmpty() },
            sshPrivateKey = privateKey ?: previous?.sshPrivateKey ?: sibling?.sshPrivateKey,
            sshPassphrase = previous?.sshPassphrase ?: sibling?.sshPassphrase,
            hostKeyFingerprint = previous?.hostKeyFingerprint ?: sibling?.hostKeyFingerprint,
            proxy = previous?.proxy ?: sibling?.proxy,
            settings = job.settings(),
            cloud = CloudMeta(
                "vultr", job.instanceId.orEmpty(), job.region, job.plan, job.accountId,
                provisioning = job.ipv4.isBlank(),
            ),
        )
        repository.save(snapshot.copy(servers = snapshot.servers.filterNot { it.id == job.jobId } + record))
    }

    private suspend fun poll(api: VultrApi, job: ProvisionJobEntity): VultrInstance {
        val id = checkNotNull(job.instanceId)
        repeat(Provisioning.POLL_ATTEMPTS) { attempt ->
            val server = runInterruptible { api.getInstance(id) }
            check(server.id == id)
            if (server.ready(job.enableIpv6)) return server
            if (attempt + 1 < Provisioning.POLL_ATTEMPTS) {
                val shift = minOf(attempt, Provisioning.POLL_MAX_SHIFT)
                pause(minOf(Provisioning.POLL_MAX_DELAY_MS, Provisioning.POLL_INITIAL_DELAY_MS shl shift))
            }
        }
        throw CloudError("Vultr: время ожидания запуска VPS истекло.")
    }

    private fun confirmDns(api: VultrApi, job: ProvisionJobEntity, auto: Boolean) {
        if (auto) {
            val zone = api.findZone(job.domain) ?: throw CloudError("Зона DNS не найдена в Vultr.")
            api.upsertDns(zone, job.domain, job.ipv4, job.ipv6)
        } else {
            val addresses = try {
                resolve(job.domain)
            } catch (_: UnknownHostException) {
                emptyList()
            }
            val expected = listOf(job.ipv4, job.ipv6).filter { it.isNotEmpty() }.map { InetAddress.getByName(it) }
            if (addresses.toSet() != expected.toSet()) {
                throw CloudError("DNS ещё не указывает на адреса VPS. Проверьте записи и повторите.")
            }
        }
    }

    private fun append(id: String, line: String) {
        output.update { logs ->
            val tail = (logs[id].orEmpty() + line.take(320)).takeLast(100)
            (logs - id).toList().takeLast(7).toMap() + (id to tail)
        }
    }

    private fun safeMessage(error: Exception): String = when (error) {
        is CloudError -> error.message.orEmpty()
        is HostKeyVerificationException -> "SSH: ключ сервера не совпадает. Соединение отклонено."
        is InstallError -> "Не удалось выполнить установку. Проверьте доступ SSH и журнал."
        else -> "Не удалось продолжить. Проверьте сеть и доступ к хранилищу."
    }
}
