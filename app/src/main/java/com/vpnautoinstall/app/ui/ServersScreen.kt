package com.vpnautoinstall.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.deploy.DirectDeployViewModel
import com.vpnautoinstall.app.ui.deploy.DirectStep
import com.vpnautoinstall.app.ui.diagnostics.DiagnosticsViewModel
import com.vpnautoinstall.app.ui.diagnostics.ServerLibrary
import com.vpnautoinstall.app.ui.diagnostics.ServerRow
import com.vpnautoinstall.app.ui.diagnostics.VerdictPill
import com.vpnautoinstall.app.ui.util.HostFilter
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.probe.RegionCatalog
import com.vpnautoinstall.core.probe.flag
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class ServerFilter(val label: String) {
    ALL("Все"), VULTR("Vultr"), SSH("SSH"), PROBLEMS("Проблемы"),
    VLESS("VLESS"), HY2("HY2"), NAIVE("NaiveProxy");

    fun matches(server: ServerRow, report: Diagnostics?): Boolean = when (this) {
        ALL -> true
        SSH -> !server.vultr
        PROBLEMS -> server.running == false || report?.params?.any { it.state == ProbeState.BAD || it.state == ProbeState.WARN } == true
        VLESS -> server.protocol == VpnProtocol.VLESS_REALITY
        HY2 -> server.protocol == VpnProtocol.HYSTERIA2
        NAIVE -> server.protocol == VpnProtocol.NAIVEPROXY
        VULTR -> server.vultr
    }
}

@Composable
internal fun ServersScreen(
    revision: Int,
    cloudSnapshot: Map<String, List<VultrInstance>>,
    requestInstances: (String, Boolean) -> Job?,
    onLock: () -> Unit,
    onDeploy: () -> Unit,
    onQr: (String) -> Unit,
    onInspect: (String) -> Unit,
    onOpenCloud: (String, String) -> Unit,
    vm: DirectDeployViewModel = viewModel(),
    diagnostics: DiagnosticsViewModel = viewModel(),
) {
    val active by diagnostics.active.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(revision, active, vm.savedId, attempt) {
        diagnostics.reload(forceCloud = false, sharedCloud = cloudSnapshot, requestInstances = requestInstances)
    }

    ScreenHeader(stringResource(R.string.servers), onLock) {
        IconButton(
            enabled = !diagnostics.discovering,
            onClick = { scope.launch { diagnostics.reload(forceCloud = true, requestInstances = requestInstances) } },
        ) {
            Icon(Icons.Outlined.Refresh, "Обновить список серверов", tint = MaterialTheme.colorScheme.primary)
        }
    }

    Button(onClick = onDeploy, modifier = Modifier.testTag("screen_servers").fillMaxWidth()) {
        Icon(Icons.Outlined.Add, null)
        Spacer(Modifier.width(KitTokens.CompactGap))
        Text(if (vm.step == DirectStep.PROGRESS) "Ход установки SSH" else "Установить VPN по SSH")
    }
    if (diagnostics.discovering) LinearProgressIndicator(Modifier.fillMaxWidth())
    val servers = diagnostics.servers
    when {
        diagnostics.failed -> ErrorBanner(stringResource(R.string.vault_error)) { attempt++ }
        servers == null -> CircularProgressIndicator()
        servers.isEmpty() && diagnostics.discovering -> Detail("Загружаем VPS Vultr…")
        servers.isEmpty() -> EmptyStateCard(
            Icons.Outlined.Dns, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer,
            R.string.no_servers, R.string.servers_hint,
        )
        else -> ServerList(servers, diagnostics, onInspect, onQr, onOpenCloud)
    }
}

@Composable
private fun ServerList(
    servers: List<ServerRow>,
    vm: DiagnosticsViewModel,
    onInspect: (String) -> Unit,
    onQr: (String) -> Unit,
    onOpenCloud: (String, String) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var ascending by rememberSaveable { mutableStateOf(true) }
    var filter by rememberSaveable { mutableStateOf(ServerFilter.ALL) }
    val query = search.trim()
    val matching = servers.filter { row ->
        filter.matches(row, vm.results[row.id]) && HostFilter.matches(query, row.name, row.host, row.label, row.cloud?.region.orEmpty())
    }
    val localIds = servers.filterNot { it.cloudOnly }.mapTo(mutableSetOf()) { it.id }
    val count = vm.checking.size
    Column(verticalArrangement = Arrangement.spacedBy(KitTokens.RowGap)) {
        SearchAndFilterBar(
            search, { search = it }, "Имя, IP или протокол",
            ServerFilter.entries, filter, { it.label }, { filter = it },
            sortLabel = if (ascending) "А–Я" else "Я–А", onSort = { ascending = !ascending },
        )
        OutlinedButton(
            onClick = { vm.check(localIds) },
            enabled = count == 0 && localIds.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (count > 0) "Проверено · ${vm.completed} из $count" else "Проверить все · ${localIds.size}")
        }
        if (count > 0) LinearProgressIndicator(
            progress = { vm.completed.toFloat() / count }, modifier = Modifier.fillMaxWidth(),
        )
        vm.error?.let { ErrorBanner(it) }
        if (matching.isEmpty()) {
            Detail(when {
                filter != ServerFilter.PROBLEMS || query.isNotEmpty() -> "Ничего не найдено."
                vm.results.isEmpty() -> "Здесь появятся серверы с ошибками и предупреждениями после проверки."
                else -> "Среди проверенных серверов проблем нет."
            })
        }
    }
    for (records in HostFilter.byName(ServerLibrary.cards(matching), ascending) { it.first().name }) {
        val server = records.first()
        key(server.id) {
            val cloud = server.cloud
            ObsidianCard(onClick = {
                if (server.cloudOnly && cloud != null) onOpenCloud(cloud.accountId.orEmpty(), cloud.instanceId)
                else onInspect(server.id)
            }) {
                SectionHeader(server.name) {
                    Icon(Icons.Outlined.ChevronRight, if (server.cloudOnly) "Открыть в Vultr" else "Открыть диагностику", tint = MaterialTheme.colorScheme.primary)
                }
                Detail(server.host)
                val flag = records.firstNotNullOfOrNull { row ->
                    vm.results[row.id]?.region?.flag?.takeIf { it.isNotBlank() }
                } ?: RegionCatalog.flagForVultrRegion(cloud?.region)
                val region = cloud?.region.orEmpty().uppercase(Locale.ROOT)
                val source = when {
                    !server.vultr -> "SSH"
                    region.isBlank() -> "Vultr"
                    else -> "Vultr · $region"
                }
                StatusPill("$flag $source".trimStart(), if (server.vultr) Tone.CLOUD else Tone.INFO)
                records.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider()
                    StatusPill(row.label, Tone.NEUTRAL)
                    val result = vm.results[row.id]
                    when {
                        result != null -> VerdictPill(result)
                        row.id in vm.checking -> StatusPill("Проверяем…", Tone.INFO)
                        row.running == false -> StatusPill("VPS не готов", Tone.WARN)
                        row.running == true -> StatusPill("VPS работает", Tone.OK)
                        else -> StatusPill("Не проверен", Tone.NEUTRAL)
                    }
                    if (records.size > 1 || row.profiles.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            if (records.size > 1) TextButton(onClick = { onInspect(row.id) }) { Text("Диагностика") }
                            if (row.profiles.isNotEmpty()) {
                                TextButton(onClick = { onQr(row.id) }) { Text("QR · ${row.profiles.size}") }
                            }
                        }
                    }
                }
            }
        }
    }
}
