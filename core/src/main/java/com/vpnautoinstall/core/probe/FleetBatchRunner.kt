package com.vpnautoinstall.core.probe

import com.vpnautoinstall.core.config.CoreConfig.Probe
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.ProbeParam
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

data class BatchProgress(val completed: Int, val total: Int, val results: Map<String, Diagnostics>)

class FleetBatchRunner(maxConcurrency: Int = Probe.FLEET_PERMITS) {
    private val permits = Semaphore(maxConcurrency.also { require(it in 1..Probe.FLEET_PERMITS) })

    /** Publish serialized snapshots in completion order on the caller's dispatcher. */
    suspend fun run(
        servers: List<ServerRecord>,
        onProgress: (BatchProgress) -> Unit,
        probe: suspend (ServerRecord) -> Diagnostics,
    ): Unit = coroutineScope {
        val progress = Mutex()
        var results = emptyMap<String, Diagnostics>()
        onProgress(BatchProgress(0, servers.size, results))
        servers.map { server ->
            async {
                val result = permits.withPermit {
                    runCatchingNonCancellation { probe(server) }.getOrElse {
                        VerdictEngine.synthesize(listOf(
                            ProbeParam("ssh", ProbeState.BAD, "ssh_error", "Проверка не завершена"),
                        ))
                    }
                }
                progress.withLock {
                    results = results + (server.id to result)
                    onProgress(BatchProgress(results.size, servers.size, results))
                }
            }
        }.awaitAll()
        Unit
    }
}
