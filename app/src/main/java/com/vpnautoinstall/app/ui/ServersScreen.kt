package com.vpnautoinstall.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.deploy.DirectDeployViewModel
import com.vpnautoinstall.app.ui.deploy.DirectStep
import com.vpnautoinstall.app.ui.diagnostics.DiagnosticsViewModel
import com.vpnautoinstall.app.ui.diagnostics.ServerRow
import com.vpnautoinstall.app.ui.diagnostics.VerdictPill
import com.vpnautoinstall.app.ui.util.HostFilter
import com.vpnautoinstall.app.ui.vultr.Detail
import com.vpnautoinstall.app.ui.vultr.Panel
import com.vpnautoinstall.app.ui.vultr.Pill
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.ProbeState
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.util.displayLabel

private enum class ServerFilter(val label: String) {
    ALL("Все"), PROBLEMS("Проблемы"), VLESS(VpnProtocol.VLESS_REALITY.displayLabel),
    HY2(VpnProtocol.HYSTERIA2.displayLabel), NAIVE(VpnProtocol.NAIVEPROXY.displayLabel), VULTR("Vultr");

    fun matches(server: ServerRow, report: Diagnostics?): Boolean = when (this) {
        ALL -> true
        PROBLEMS -> report?.params?.any { it.state == ProbeState.BAD || it.state == ProbeState.WARN } == true
        VLESS -> server.protocol == VpnProtocol.VLESS_REALITY
        HY2 -> server.protocol == VpnProtocol.HYSTERIA2
        NAIVE -> server.protocol == VpnProtocol.NAIVEPROXY
        VULTR -> server.vultr
    }
}

@Composable
internal fun ServersScreen(
    revision: Int,
    onDeploy: () -> Unit,
    onQr: (String) -> Unit,
    onInspect: (String) -> Unit,
    vm: DirectDeployViewModel = viewModel(),
    diagnostics: DiagnosticsViewModel = viewModel(),
) {
    val active by diagnostics.active.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision, active, vm.savedId, attempt) { diagnostics.reload() }

    Button(onClick = onDeploy, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Add, null)
        Spacer(Modifier.width(8.dp))
        Text(if (vm.step == DirectStep.PROGRESS) "Ход установки SSH" else "Установить VPN по SSH")
    }
    val servers = diagnostics.servers
    when {
        diagnostics.failed -> {
            Text(stringResource(R.string.vault_error), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
        }
        servers == null -> CircularProgressIndicator()
        servers.isEmpty() -> EmptyState(
            Icons.Outlined.Dns, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer,
            R.string.no_servers, R.string.servers_hint,
        )
        else -> ServerList(servers, diagnostics, onInspect, onQr)
    }
}

@Composable
private fun ServerList(
    servers: List<ServerRow>,
    vm: DiagnosticsViewModel,
    onInspect: (String) -> Unit,
    onQr: (String) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var ascending by rememberSaveable { mutableStateOf(true) }
    var filter by rememberSaveable { mutableStateOf(ServerFilter.ALL) }
    val query = search.trim()
    val matching = servers.filter { row ->
        filter.matches(row, vm.results[row.id]) && HostFilter.matches(query, row.name, row.host, row.label)
    }
    val count = vm.checking.size
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Имя, IP или протокол") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                TextButton(onClick = { ascending = !ascending }) { Text(if (ascending) "А–Я" else "Я–А") }
            },
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ServerFilter.entries.forEach { option ->
                FilterChip(filter == option, { filter = option }, label = { Text(option.label) })
            }
        }
        OutlinedButton(
            onClick = { vm.check(servers.map { it.id }.toSet()) },
            enabled = count == 0,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (count > 0) "Проверено · ${vm.completed} из $count" else "Проверить все · ${servers.size}")
        }
        if (count > 0) LinearProgressIndicator(
            progress = { vm.completed.toFloat() / count }, modifier = Modifier.fillMaxWidth(),
        )
        vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (matching.isEmpty()) {
            Detail(when {
                filter != ServerFilter.PROBLEMS || query.isNotEmpty() -> "Ничего не найдено."
                vm.results.isEmpty() -> "Здесь появятся серверы с ошибками и предупреждениями после проверки."
                else -> "Среди проверенных серверов проблем нет."
            })
        }
    }
    for (server in HostFilter.byName(matching, ascending) { it.name }) {
        key(server.id) {
            Panel(Modifier.clickable { onInspect(server.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(server.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Icon(Icons.Outlined.ChevronRight, "Открыть диагностику", tint = MaterialTheme.colorScheme.primary)
                }
                Detail("${server.host} · ${server.label}" + if (server.vultr) " · Vultr" else "")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    val result = vm.results[server.id]
                    when {
                        result != null -> VerdictPill(result)
                        server.id in vm.checking -> Pill("Проверяем…", MaterialTheme.colorScheme.primary)
                        else -> Pill("Не проверен", MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (server.profiles.isNotEmpty()) {
                        TextButton(onClick = { onQr(server.id) }) { Text("QR · ${server.profiles.size}") }
                    }
                }
            }
        }
    }
}
