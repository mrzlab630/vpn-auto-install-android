package com.vpnautoinstall.app.probe

import com.vpnautoinstall.app.AppContainer
import com.vpnautoinstall.core.deploy.DeployPlanner
import com.vpnautoinstall.core.model.DetectionReport
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.ProbeParam
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VpnStatus
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.probe.BatchProgress
import com.vpnautoinstall.core.probe.DirectProber
import com.vpnautoinstall.core.probe.FleetBatchRunner
import com.vpnautoinstall.core.probe.VerdictEngine
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.ssh.SshExecutor
import com.vpnautoinstall.core.ssh.SshSessionFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

class DiagnosticsRunner(
    private val container: AppContainer,
    private val direct: () -> DirectProber,
) {
    private val fleet = FleetBatchRunner()

    suspend fun checkServers(ids: Set<String>, onProgress: (BatchProgress) -> Unit) {
        // Release the vault mutex before opening sockets; only host-pin IO is needed during SSH.
        val (records, factory) = container.withVault { repository ->
            val snapshot = repository.load()
            val records = snapshot.servers.filter { it.id in ids }.map { it.copy(proxy = it.proxy ?: snapshot.proxy) }
            check(records.size == ids.size)
            records to SshSessionFactory(repository)
        }
        fleet.run(records, onProgress) { checkRecord(it, factory) }
    }

    suspend fun checkInstance(accountId: String, instance: VultrInstance): Diagnostics {
        val (known, factory) = container.withVault { repository ->
            val snapshot = repository.load()
            val matches = snapshot.servers.filter { record ->
                val cloud = record.cloud
                cloud?.provider == "vultr" && cloud.accountId == accountId && cloud.instanceId == instance.id &&
                    record.host == instance.mainIp
            }
            val record = matches.firstOrNull { it.settings != null } ?: matches.firstOrNull()
            record?.copy(proxy = record.proxy ?: snapshot.proxy) to SshSessionFactory(repository)
        }
        return if (known != null) checkRecord(known, factory)
        else runInterruptible(Dispatchers.IO) {
            VerdictEngine.externalOnly(instance.mainIp, prober = direct())
        }
    }

    private suspend fun checkRecord(record: ServerRecord, factory: SshSessionFactory): Diagnostics =
        runInterruptible(Dispatchers.IO) {
            container.lock.requireAccess()
            val settings = record.settings
            val hasSsh = record.sshPrivateKey?.isEmpty() == false || record.sshPassword?.isEmpty() == false
            if (!hasSsh && settings == null) {
                return@runInterruptible VerdictEngine.externalOnly(record.host, record.sshPort, prober = direct())
            }
            val started = System.nanoTime()
            var failure: String? = null
            val result = if (!hasSsh) null else try {
                val planner = DeployPlanner(container.scriptAssembler)
                val plan = if (settings == null) planner.planDetect() else planner.planStatus(settings)
                SshExecutor.executePlan(factory, record, plan)
            } catch (e: CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                throw e
            } catch (e: HostKeyVerificationException) {
                failure = if (e.expectedFingerprint != null) "Ключ SSH изменился" else "Ключ SSH не подтверждён"
                null
            } catch (_: Exception) {
                failure = "Не удалось получить состояние по SSH"
                null
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000
            val ssh = when {
                !hasSsh -> ProbeParam("ssh", ProbeState.SKIP, "no_ssh", "Нет данных SSH")
                failure != null -> ProbeParam("ssh", ProbeState.BAD, "ssh_error", failure, elapsed)
                else -> ProbeParam("ssh", ProbeState.OK, detail = "Состояние получено", latencyMs = elapsed)
            }
            container.lock.requireAccess()
            val prober = direct()
            val ip = prober.probeTcp(record.host, record.sshPort)
            if (settings != null) {
                VerdictEngine.vpnDiagnostics(record.host, settings, result as? VpnStatus, ssh, ip, prober)
            } else {
                val services = (result as? DetectionReport)?.services?.values.orEmpty()
                val detected = services.firstOrNull { it.active } ?: services.firstOrNull { it.unitPresent || it.configPresent }
                VerdictEngine.detectorDiagnostics(ssh, ip, detected)
            }
        }
}
