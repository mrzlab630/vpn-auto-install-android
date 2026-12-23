package com.vpnautoinstall.app.probe

import com.vpnautoinstall.app.AppContainer
import com.vpnautoinstall.app.ui.diagnostics.CloudRef
import com.vpnautoinstall.app.ui.diagnostics.ServerLibrary
import com.vpnautoinstall.app.ui.diagnostics.hasSsh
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
import com.vpnautoinstall.core.probe.DirectSocketProvider
import com.vpnautoinstall.core.probe.FleetBatchRunner
import com.vpnautoinstall.core.probe.IpGeoLookup
import com.vpnautoinstall.core.probe.RegionCatalog
import com.vpnautoinstall.core.probe.VerdictEngine
import com.vpnautoinstall.core.ssh.HostKeyVerificationException
import com.vpnautoinstall.core.ssh.InstallError
import com.vpnautoinstall.core.ssh.SshExecutor
import com.vpnautoinstall.core.ssh.SshSessionFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

// Keep real SSH/service evidence, but an absent device network is not a DNS or port failure.
internal fun Diagnostics.withoutNetwork(datacenter: String?): Diagnostics {
    val evidence = params.map {
        when (it.key) {
            "direct_ip", "vpn_tcp", "vpn_udp", "tls_sni" ->
                ProbeParam(it.key, ProbeState.SKIP, "oserror", "Ошибка сети")
            else -> it
        }
    }
    return VerdictEngine.synthesize(evidence).copy(region = RegionCatalog.fallbackGeoRegion("", datacenter))
}

class DiagnosticsRunner(
    private val container: AppContainer,
    private val direct: () -> DirectSocketProvider,
) {
    private val fleet = FleetBatchRunner()
    private val geoLookup by lazy { IpGeoLookup() }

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
            val target = CloudRef(accountId, instance)
            val matches = snapshot.servers.filter {
                target.matches(it.cloud, it.host) && ServerLibrary.matchesAddress(it.host, instance.mainIp, instance.ipv6)
            }
            val record = matches.maxByOrNull { (if (it.hasSsh) 2 else 0) + (if (it.settings != null) 1 else 0) }
            record?.copy(proxy = record.proxy ?: snapshot.proxy) to SshSessionFactory(repository)
        }
        return if (known != null) checkRecord(known, factory, known.cloud?.region ?: instance.region)
        else runInterruptible(Dispatchers.IO) {
            checkWithRegion(instance.mainIp, instance.region) { prober ->
                VerdictEngine.externalOnly(instance.mainIp, prober = prober)
            }
        }
    }

    private fun checkWithRegion(
        host: String,
        datacenter: String?,
        check: (DirectProber) -> Diagnostics,
    ): Diagnostics {
        container.lock.requireAccess()
        // Snapshot once for DNS, TCP/TLS and UDP, only after any SSH work has finished.
        val sockets = direct()
        val result = check(DirectProber(sockets))
        container.lock.requireAccess()
        if (sockets is AndroidDirectSocketProvider && !sockets.available) return result.withoutNetwork(datacenter)
        // Location is metadata, never evidence for or against blocking.
        return result.copy(region = geoLookup.lookup(host, sockets, datacenter))
    }

    private suspend fun checkRecord(
        record: ServerRecord,
        factory: SshSessionFactory,
        datacenter: String? = record.cloud?.region,
    ): Diagnostics =
        runInterruptible(Dispatchers.IO) {
            container.lock.requireAccess()
            val settings = record.settings
            val hasSsh = record.hasSsh
            if (!hasSsh && settings == null) {
                return@runInterruptible checkWithRegion(record.host, datacenter) { prober ->
                    VerdictEngine.externalOnly(record.host, record.sshPort, prober = prober)
                }
            }
            val started = System.nanoTime()
            var reason = "ssh_error"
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
                if (e.expectedFingerprint != null) {
                    reason = "ssh_host_changed"
                    failure = "Ключ SSH изменился. Соединение отклонено."
                } else {
                    reason = "ssh_host_unverified"
                    failure = "Подтвердите ключ в разделе «Доступ SSH»: ${e.actualFingerprint}"
                }
                null
            } catch (e: InstallError) {
                failure = e.message.take(320).ifBlank { "Не удалось получить состояние по SSH" }
                null
            } catch (_: Exception) {
                failure = "Не удалось получить состояние по SSH"
                null
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000
            val ssh = when {
                !hasSsh -> ProbeParam("ssh", ProbeState.SKIP, "no_ssh", "Нет данных SSH")
                failure != null -> ProbeParam("ssh", ProbeState.BAD, reason, failure, elapsed)
                else -> ProbeParam("ssh", ProbeState.OK, detail = "Состояние получено", latencyMs = elapsed)
            }
            checkWithRegion(record.host, datacenter) { prober ->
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
}
