package com.vpnautoinstall.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val scope = rememberCoroutineScope()
    fun retry() {
        scope.launch { diagnostics.reload(forceCloud = true, sharedCloud = cloudSnapshot, requestInstances = requestInstances) }
    }
    LaunchedEffect(revision, active, vm.savedId) {
        diagnostics.reload(forceCloud = false, sharedCloud = cloudSnapshot, requestInstances = requestInstances)
    }

    Box(Modifier.testTag("screen_servers").fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.screenWidth().fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(horizontal = KitTokens.ScreenPadding)
                .padding(top = KitTokens.ScreenPadding, bottom = KitTokens.FabClearance),
            verticalArrangement = Arrangement.spacedBy(KitTokens.ListGap),
        ) {
            ScreenHeader(stringResource(R.string.servers), onLock) {
                IconButton(
                    modifier = Modifier.size(KitTokens.IconButtonSize),
                    enabled = !diagnostics.discovering,
                    onClick = ::retry,
                ) {
                    Icon(Icons.Outlined.Refresh, "Обновить список серверов", tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (diagnostics.discovering) LinearProgressIndicator(Modifier.fillMaxWidth())
            val servers = diagnostics.servers
            when {
                diagnostics.failed -> ErrorBanner(stringResource(R.string.vault_error), onRetry = ::retry)
                servers == null -> CircularProgressIndicator()
                servers.isEmpty() && diagnostics.discovering -> Detail("Загружаем VPS Vultr…")
                servers.isEmpty() -> EmptyStateCard(
                    Icons.Outlined.Dns, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer,
                    R.string.no_servers, R.string.servers_hint,
                )
                else -> ServerList(servers, diagnostics, onInspect, onQr, onOpenCloud)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).screenWidth().padding(KitTokens.CardPadding),
            contentAlignment = Alignment.BottomEnd) {
            AuroraExtendedFab(
                label = if (vm.step == DirectStep.PROGRESS) "Ход установки SSH" else "Добавить",
                onClick = onDeploy,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    Column(verticalArrangement = Arrangement.spacedBy(KitTokens.ListGap)) {
        SearchAndFilterBar(
            search, { search = it }, "Имя, IP или протокол",
            ServerFilter.entries, filter, { it.label }, { filter = it },
            sortLabel = if (ascending) "А–Я" else "Я–А", onSort = { ascending = !ascending },
            columns = 3,
        )
        val colors = MaterialTheme.colorScheme
        val batchShape = RoundedCornerShape(28.dp)
        Box(Modifier.fillMaxWidth().height(44.dp).clip(batchShape)) {
            Button(
                onClick = { vm.check(localIds) },
                enabled = count == 0 && localIds.isNotEmpty(),
                modifier = Modifier.fillMaxSize(),
                shape = batchShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryContainer, contentColor = colors.primary,
                    disabledContainerColor = colors.primaryContainer,
                    disabledContentColor = if (count > 0) colors.primary else colors.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Outlined.MonitorHeart, null, Modifier.size(20.dp))
                Spacer(Modifier.width(KitTokens.CompactGap))
                Text(if (count > 0) "Проверено · ${vm.completed} из $count" else "Проверить все · ${localIds.size}",
                    fontSize = 15.sp)
            }
            if (count > 0) LinearProgressIndicator(
                progress = { vm.completed.toFloat() / count },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
            )
        }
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
            val flag = records.firstNotNullOfOrNull { row ->
                vm.results[row.id]?.region?.flag?.takeIf { it.isNotBlank() }
            } ?: RegionCatalog.flagForVultrRegion(cloud?.region)
            val region = cloud?.region.orEmpty().uppercase(Locale.ROOT)
            val source = when {
                !server.vultr -> "SSH"
                region.isBlank() -> "Vultr"
                else -> "Vultr $region"
            }
            HostCard(
                name = server.name, address = server.host, flag = flag, cloud = server.vultr,
                description = if (server.cloudOnly) "Открыть в Vultr" else "Открыть диагностику",
                onClick = {
                    if (server.cloudOnly && cloud != null) onOpenCloud(cloud.accountId.orEmpty(), cloud.instanceId)
                    else onInspect(server.id)
                },
            ) {
                records.forEachIndexed { index, row ->
                    if (index > 0) RuleDivider()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val label = when {
                                row.protocol == null -> source
                                row.profiles.isNotEmpty() -> "${row.label}\n$source"
                                else -> "${row.label} · $source"
                            }
                            Text(label, Modifier.align(Alignment.CenterVertically), fontSize = 13.sp,
                                lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (records.size > 1) {
                                TextButton(onClick = { onInspect(row.id) },
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                    contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    Text("Диагностика", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (row.profiles.isNotEmpty()) {
                                TextButton(onClick = { onQr(row.id) },
                                    modifier = Modifier.align(Alignment.CenterVertically).height(34.dp),
                                    colors = ButtonDefaults.textButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer),
                                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("QR · ${row.profiles.size}", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        val result = vm.results[row.id]
                        when {
                            result != null -> VerdictPill(result, maxLines = 1)
                            row.id in vm.checking -> StatusPill("Проверяем…", Tone.INFO, maxLines = 1)
                            row.running == false -> StatusPill("VPS не готов", Tone.WARN, maxLines = 1)
                            row.running == true -> StatusPill("VPS работает", Tone.OK, maxLines = 1)
                            else -> StatusPill("Не проверен", Tone.NEUTRAL, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
