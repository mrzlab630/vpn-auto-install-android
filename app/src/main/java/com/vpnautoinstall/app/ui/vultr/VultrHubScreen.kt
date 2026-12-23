package com.vpnautoinstall.app.ui.vultr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.lock.IdentityConfirmationGate
import com.vpnautoinstall.app.provisioning.ProvisionJobEntity
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.app.ui.VaultDocuments
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.probe.RegionCatalog
import com.vpnautoinstall.core.util.protocolLabel
import java.util.Locale
import kotlin.math.abs

internal fun money(value: Double?) = value?.let { String.format(Locale.US, "\$%.2f", it) } ?: "—"

@Composable
internal fun VultrSection(
    onLock: () -> Unit,
    onQr: (String, Int) -> Unit,
    vm: VultrViewModel,
    identityGate: IdentityConfirmationGate,
    isUnlocked: () -> Boolean,
    documents: VaultDocuments,
    revision: Int,
    onVaultChanged: () -> Unit,
) {
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val home = vm.route == VultrRoute.HUB
    BackHandler(enabled = !home) { vm.back() }
    LaunchedEffect(vm) { vm.ensureLoaded() }
    LaunchedEffect(revision) {
        if (home && vm.accountsLoaded) vm.refreshLibrary()
    }
    Column(
        Modifier.screenWidth().fillMaxHeight().padding(horizontal = KitTokens.ScreenPadding)
            .padding(top = KitTokens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
    ) {
        ScreenHeader(vm.route.title, onLock, onBack = if (home) null else vm::back, cloud = true)
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.secondary)
        key(vm.route) {
            when (vm.route) {
                VultrRoute.HUB -> VultrHubScreen(vm, jobs.filter { it.accountId == vm.accountId }, onVaultChanged)
                VultrRoute.INSPECTOR -> vm.selected?.let {
                    VpsInspectorScreen(vm, it, jobs, documents, revision, onVaultChanged, onQr,
                        identityGate, isUnlocked)
                }
                VultrRoute.WIZARD -> VpsWizardScreen(vm)
                VultrRoute.PROGRESS -> {
                    val job = jobs.firstOrNull { it.jobId == vm.currentJobId }
                    if (job != null) DeployProgressScreen(vm, job) { onQr(it, 0) }
                    else CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
internal fun VultrHubScreen(vm: VultrViewModel, jobs: List<ProvisionJobEntity>, onVaultChanged: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val filtered = vm.filtered()
    val pending = jobs.filter { it.state !in setOf(ProvisionJobState.DONE, ProvisionJobState.CANCELLED) }
    val showJobs = pending + jobs.filter { it.state == ProvisionJobState.DONE }.take(1)
    Box(Modifier.testTag("screen_vultr").fillMaxSize()) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
            contentPadding = PaddingValues(bottom = 100.dp),
        ) {
            vm.error?.let { error ->
                item {
                    if (vm.accountsLoaded) ErrorBanner(error)
                    else ErrorBanner(error, onRetry = vm::ensureLoaded)
                }
            }
            if (vm.accounts.isEmpty()) {
                if (vm.accountsLoaded && !vm.busy && vm.error == null) {
                    item {
                        EmptyStateCard(Icons.Outlined.CloudQueue, colors.secondary, colors.secondaryContainer,
                            R.string.no_vultr_accounts, R.string.vultr_hint)
                    }
                    item {
                        Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Добавить аккаунт")
                        }
                    }
                }
            } else {
                item {
                    val balance = vm.info?.balance
                    ObsidianCard(high = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(vm.accounts[vm.accountId].orEmpty(), Modifier.weight(1f), color = colors.secondary)
                            TextButton(onClick = { adding = true }, enabled = !vm.busy) { Text("+ Аккаунт") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (balance != null && balance < 0) "Кредит" else "Баланс")
                                Text(money(balance?.let { abs(it) }), style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = vm::refreshBalance, enabled = !vm.refreshingBalance) {
                                RefreshIcon(vm.refreshingBalance, "Обновить баланс")
                            }
                        }
                        vm.balanceError?.let { ErrorBanner(it) }
                        Text("Текущие расходы: ${money(vm.info?.pendingCharges)}   ·   VPS: ${vm.instances.size}",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (vm.accounts.size > 1) item { AccountPicker(vm) }
                items(showJobs, key = { "job:${it.jobId}" }) { job ->
                    ObsidianCard(onClick = { vm.progress(job.jobId) }) {
                        SectionHeader("${job.hostname} · ${protocolLabel(job.protocol)}")
                        StatusPill(job.progress(), if (job.state == ProvisionJobState.FAILED) Tone.BAD else Tone.INFO)
                    }
                }
                item {
                    SectionHeader("Серверы Vultr") {
                        TextButton(onClick = vm::refreshInstances, enabled = !vm.refreshingInstances) {
                            RefreshIcon(vm.refreshingInstances, "Обновить список VPS")
                            Spacer(Modifier.width(KitTokens.CompactGap))
                            Text("Обновить", color = colors.secondary)
                        }
                    }
                    vm.instancesError?.let { ErrorBanner(it) }
                    SearchAndFilterBar(
                        vm.search, { vm.search = it }, "Имя, IP или регион",
                        InstanceFilter.entries, vm.filter, { it.title }, { vm.filter = it },
                        sortLabel = vm.sort.title, onSort = { sorting = true },
                    ) {
                        DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                            InstanceSort.entries.forEach { option ->
                                DropdownMenuItem(text = { Text(option.title) }, onClick = {
                                    vm.sort = option
                                    sorting = false
                                })
                            }
                        }
                    }
                }
                if (filtered.isEmpty() && !vm.busy && !vm.refreshingInstances && vm.instancesError == null) item {
                    Detail(if (vm.instances.isEmpty()) "На аккаунте пока нет VPS." else "Ничего не найдено.")
                }
                items(filtered, key = { it.id }) { server -> InstanceCard(vm, server) }
            }
        }
        if (vm.info != null) ExtendedFloatingActionButton(
            text = { Text("Создать VPS") },
            icon = { Icon(Icons.Outlined.Add, null) },
            onClick = vm::openWizard,
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = KitTokens.CardPadding),
            containerColor = colors.secondary, contentColor = colors.onSecondary,
        )
    }
    if (adding) VultrAccountSheet(existing = false, dismiss = { adding = false }, save = vm::saveAccount) { id ->
        onVaultChanged()
        vm.selectAccount(id)
    }
}

@Composable
private fun RefreshIcon(refreshing: Boolean, description: String) {
    val tint = MaterialTheme.colorScheme.secondary
    if (refreshing) {
        CircularProgressIndicator(Modifier.size(20.dp), color = tint, strokeWidth = 2.dp)
    } else {
        Icon(Icons.Outlined.Refresh, description, tint = tint)
    }
}

@Composable
internal fun AccountPicker(vm: VultrViewModel) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
        vm.accounts.forEach { (id, name) ->
            FilterChip(vm.accountId == id, { vm.selectAccount(id) }, label = { Text(name) }, enabled = !vm.busy)
        }
    }
}

@Composable
private fun InstanceCard(vm: VultrViewModel, server: VultrInstance) {
    ObsidianCard(onClick = { vm.inspect(server) }) {
        SectionHeader(server.displayName)
        val category = vm.category(server)
        StatusPill(category.title, when (category) {
            InstanceFilter.PENDING -> Tone.WARN
            InstanceFilter.SAVED -> Tone.OK
            else -> Tone.CLOUD
        })
        Text(server.mainIp.ifBlank { "Ожидаем IP" }, color = MaterialTheme.colorScheme.primary)
        val flag = vm.checkedFlag(server) ?: RegionCatalog.flagForVultrRegion(server.region)
        Detail("$flag ${server.region.uppercase(Locale.ROOT)}  ·  ${server.plan}  ·  ${money(vm.price(server))}/мес.".trimStart())
    }
}
