package com.vpnautoinstall.app.provisioning

import com.vpnautoinstall.app.VaultAccess
import com.vpnautoinstall.app.config.AppConfig.Provisioning
import com.vpnautoinstall.app.lock.LockController.ServiceLease
import com.vpnautoinstall.core.cloud.CloudError
import com.vpnautoinstall.core.deploy.DeployPlanner
import com.vpnautoinstall.core.deploy.InstallBundle
import com.vpnautoinstall.core.deploy.XrayBundle
import com.vpnautoinstall.core.model.RemoteResult
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.profile.ProfileGenerator
import com.vpnautoinstall.core.ssh.InstallError
import com.vpnautoinstall.core.ssh.SshExecutor
import com.vpnautoinstall.core.ssh.SshSessionFactory
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

interface DeploymentRunner {
    suspend fun awaitSsh(job: ProvisionJobEntity, lease: ServiceLease)
    suspend fun deploy(job: ProvisionJobEntity, lease: ServiceLease, onLog: (String) -> Unit)
}

internal fun RemoteResult.withClientProfiles(endpoint: ServerRecord, bundle: InstallBundle): RemoteResult {
    val profiles = ProfileGenerator.buildProfiles(endpoint.host, checkNotNull(endpoint.settings), bundle, this)
    val xray = bundle as? XrayBundle
    return copy(
        profiles = profiles, publicKey = xray?.publicKey, privateKey = xray?.privateKey,
        clientId = xray?.clients?.values?.first(),
    )
}

internal class SshDeploymentRunner(
    private val vault: VaultAccess,
    private val planner: () -> DeployPlanner,
) : DeploymentRunner {
    override suspend fun awaitSsh(job: ProvisionJobEntity, lease: ServiceLease) {
        val (endpoint, factory) = vault.withVault(lease) { repository ->
            val snapshot = repository.load()
            val server = snapshot.servers.single { it.id == job.jobId }
            server.copy(proxy = server.proxy ?: snapshot.proxy) to SshSessionFactory(repository) { _, _, _, key ->
                job.approvedFingerprint == key
            }
        }
        if (endpoint.sshPrivateKey?.isEmpty() != false && endpoint.sshPassword?.isEmpty() != false) {
            throw CloudError("В хранилище и ответе Vultr нет учётных данных SSH.")
        }
        repeat(Provisioning.SSH_ATTEMPTS) { attempt ->
            try {
                runInterruptible { factory.checkConnection(endpoint) }
                return
            } catch (error: InstallError) {
                if (attempt + 1 == Provisioning.SSH_ATTEMPTS) throw error
                delay(Provisioning.SSH_RETRY_DELAY_MS)
            }
        }
    }

    override suspend fun deploy(job: ProvisionJobEntity, lease: ServiceLease, onLog: (String) -> Unit) {
        // Persist the exact material before SFTP; a restart must not rotate client credentials.
        val (endpoint, factory, plan) = vault.withVault(lease) { repository ->
            val snapshot = repository.load()
            val server = snapshot.servers.single { it.id == job.jobId }
            if (server.result != null) return@withVault null
            val endpoint = server.copy(proxy = server.proxy ?: snapshot.proxy)
            val prepared = snapshot.installBundles[job.jobId]
            val plan = planner().planInstall(endpoint, prepared = prepared)
            if (prepared == null) {
                repository.save(snapshot.copy(
                    installBundles = snapshot.installBundles + (job.jobId to checkNotNull(plan.bundle)),
                ))
            }
            Triple(endpoint, SshSessionFactory(repository), plan)
        } ?: return
        val remote = runInterruptible { SshExecutor.executePlan(factory, endpoint, plan, onLog) as RemoteResult }
        val result = remote.withClientProfiles(endpoint, checkNotNull(plan.bundle))
        withContext(NonCancellable) {
            vault.withVault(lease) { repository ->
                val latest = repository.load()
                repository.save(latest.copy(servers = latest.servers.map {
                    if (it.id == job.jobId) it.copy(result = result) else it
                }))
            }
        }
    }
}
