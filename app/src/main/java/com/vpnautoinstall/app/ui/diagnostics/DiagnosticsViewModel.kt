package com.vpnautoinstall.app.ui.diagnostics

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.profile.DesktopInterop
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal fun cloudInventory(snapshot: Map<String, List<VultrInstance>>): List<CloudRef> =
    snapshot.flatMap { (id, instances) -> instances.map { CloudRef(id, it) } }

internal class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as VpnAutoInstallApp).container
    val active = container.provisioning.active
    var servers by mutableStateOf<List<ServerRow>?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var results by mutableStateOf<Map<String, Diagnostics>>(emptyMap())
        private set
    var checking by mutableStateOf<Set<String>>(emptySet())
        private set
    var completed by mutableStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var discovering by mutableStateOf(false)
        private set
    private var localRows: List<ServerRow>? = null
    private var cloudCache: List<CloudRef> = emptyList()
    private var discovery: Job? = null
    private var batch: Job? = null

    init {
        viewModelScope.launch {
            container.lock.isLocked.collect { locked ->
                if (locked) clearSession()
            }
        }
    }

    private fun clearSession() {
        discovery?.cancel()
        discovery = null
        discovering = false
        batch?.cancel()
        batch = null
        checking = emptySet()
        completed = 0
        localRows = null
        cloudCache = emptyList()
        servers = null
        results = emptyMap()
        failed = false
        error = null
    }

    override fun onCleared() {
        clearSession()
        super.onCleared()
    }

    fun syncCloudCache(snapshot: Map<String, List<VultrInstance>>) {
        if (container.lock.isLocked.value) return
        // This is the complete session snapshot, including accounts that now have zero VPS.
        cloudCache = cloudInventory(snapshot)
        localRows?.let { servers = ServerLibrary.merge(it, cloudCache) }
    }

    suspend fun reload(
        forceCloud: Boolean = false,
        sharedCloud: Map<String, List<VultrInstance>> = emptyMap(),
        requestInstances: ((String, Boolean) -> Job?)? = null,
    ) {
        failed = false
        if (requestInstances != null || sharedCloud.isNotEmpty()) syncCloudCache(sharedCloud)
        runCatchingNonCancellation {
            container.withVault { repository ->
                val data = repository.load()
                data.servers.map(ServerLibrary::local) to data.vultrAccounts.map { it.id }
            }
        }.onSuccess { (rows, accounts) ->
            if (container.lock.isLocked.value) return
            localRows = rows
            servers = ServerLibrary.merge(rows, cloudCache)
            val ids = rows.mapTo(mutableSetOf()) { it.id }
            results = results.filterKeys { it in ids }

            // The detail screen only needs local edits. Discovery belongs to the library,
            // and its requests outlive the composable that started them.
            if (requestInstances == null) return
            val pending = accounts.filter { forceCloud || it !in sharedCloud }
            if (pending.isEmpty()) return
            if (discovery?.isActive == true) {
                if (!forceCloud) return
                // Replace only the waiter. VultrViewModel owns and coalesces in-flight requests.
                discovery?.cancel()
            }
            discovering = true
            discovery = viewModelScope.launch {
                try {
                    for (id in pending) {
                        ensureActive()
                        if (container.lock.isLocked.value) break
                        requestInstances(id, forceCloud)?.join()
                    }
                } finally {
                    if (isActive) discovering = false
                }
            }
        }.onFailure {
            if (!container.lock.isLocked.value) failed = true
        }
    }

    fun check(ids: Set<String>) {
        if (container.lock.isLocked.value || checking.isNotEmpty() || ids.isEmpty()) return
        checking = ids
        completed = 0
        error = null
        results = results - ids
        batch = viewModelScope.launch {
            try {
                container.diagnostics.checkServers(ids) { progress ->
                    if (isActive && !container.lock.isLocked.value) {
                        completed = progress.completed
                        results = results + progress.results
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                error = "Не удалось запустить проверку. Обновите список серверов."
            } finally {
                if (isActive) checking = emptySet()
            }
        }
    }

    fun sshSaved(id: String) {
        results = results - id
        error = null
    }

    suspend fun profileUri(id: String, index: Int): String = container.withVault { repository ->
        val server = repository.load().servers.single { it.id == id }
        DesktopInterop.clientUri(checkNotNull(server.result).profiles[index])
    }

    /** Local removal only. A resumable job still needs its credentials and prepared bundle. */
    suspend fun remove(id: String): Boolean {
        val job = container.jobs.get(id)
        if (job != null && job.state != ProvisionJobState.DONE && job.state != ProvisionJobState.CANCELLED) {
            return false
        }
        container.withVault { repository ->
            val snapshot = repository.load()
            repository.save(snapshot.copy(
                servers = snapshot.servers.filterNot { it.id == id },
                installBundles = snapshot.installBundles - id,
            ))
        }
        results = results - id
        localRows = localRows?.filterNot { it.id == id }
        servers = localRows?.let { ServerLibrary.merge(it, cloudCache) }
        return true
    }
}
