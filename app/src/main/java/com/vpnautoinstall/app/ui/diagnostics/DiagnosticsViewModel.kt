package com.vpnautoinstall.app.ui.diagnostics

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.app.ui.vultr.title
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.profile.DesktopInterop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class ServerRow(
    val id: String,
    val name: String,
    val host: String,
    val protocol: VpnProtocol?,
    val vultr: Boolean,
    val profiles: List<String>,
) {
    val label get() = protocol?.title ?: "SSH"
}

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
    private var batch: Job? = null

    init {
        viewModelScope.launch {
            container.lock.isLocked.collect { locked ->
                if (locked) {
                    batch?.cancel()
                    servers = null
                    results = emptyMap()
                    error = null
                }
            }
        }
    }

    suspend fun reload() {
        failed = false
        try {
            val rows = container.withVault { repository ->
                repository.load().servers.map { record ->
                    ServerRow(
                        record.id, record.name, record.host,
                        VpnProtocol.entries.firstOrNull { it.id == record.protocolLabel },
                        record.cloud?.provider == "vultr", record.result?.profiles.orEmpty().map { it.name },
                    )
                }
            }
            servers = rows
            val ids = rows.mapTo(mutableSetOf()) { it.id }
            results = results.filterKeys { it in ids }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    fun check(ids: Set<String>) {
        if (checking.isNotEmpty() || ids.isEmpty()) return
        checking = ids
        completed = 0
        error = null
        results = results - ids
        batch = viewModelScope.launch {
            try {
                container.diagnostics.checkServers(ids) { progress ->
                    completed = progress.completed
                    results = results + progress.results
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Не удалось запустить проверку. Обновите список серверов."
            } finally {
                checking = emptySet()
            }
        }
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
        servers = servers?.filterNot { it.id == id }
        return true
    }
}
