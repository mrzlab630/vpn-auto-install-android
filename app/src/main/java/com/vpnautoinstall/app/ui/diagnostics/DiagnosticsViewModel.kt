package com.vpnautoinstall.app.ui.diagnostics

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.core.cloud.VultrClient
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.profile.DesktopInterop
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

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
        servers = null
        results = emptyMap()
        failed = false
        error = null
    }

    override fun onCleared() {
        clearSession()
        super.onCleared()
    }

    suspend fun reload() {
        discovery?.cancel()
        discovering = false
        failed = false
        runCatchingNonCancellation {
            container.withVault { repository ->
                val data = repository.load()
                Triple(data.servers.map(ServerLibrary::local), data.vultrAccounts, data.proxy)
            }
        }.onSuccess { (rows, accounts, proxy) ->
            if (container.lock.isLocked.value) return
            servers = rows
            val ids = rows.mapTo(mutableSetOf()) { it.id }
            results = results.filterKeys { it in ids }
            discovering = accounts.isNotEmpty()
            discovery = viewModelScope.launch {
                val inventory = mutableListOf<CloudRef>()
                for (account in accounts) {
                    ensureActive()
                    if (container.lock.isLocked.value) return@launch
                    val refs = runCatchingNonCancellation {
                        runInterruptible(Dispatchers.IO) {
                            VultrClient(account.apiKey, proxy).listInstances().map { CloudRef(account.id, it) }
                        }
                    }.getOrNull().orEmpty()
                    inventory.addAll(refs)
                }
                ensureActive()
                if (!container.lock.isLocked.value) {
                    servers = ServerLibrary.merge(rows, inventory)
                    discovering = false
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
        discovery?.cancel()
        discovering = false
        results = results - id
        servers = servers?.filterNot { it.id == id }
        return true
    }
}
