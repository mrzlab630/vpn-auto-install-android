package com.vpnautoinstall.app.ui.vultr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.config.AppConfig.Ui
import com.vpnautoinstall.app.provisioning.ProvisionJobEntity
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.app.ui.theme.Aurora
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.util.protocolLabel
import java.util.Locale
import kotlin.math.abs

internal fun money(value: Double?) = value?.let { String.format(Locale.US, "\$%.2f", it) } ?: "—"

@Composable
internal fun VultrSection(onLock: () -> Unit, onQr: (String) -> Unit, vm: VultrViewModel = viewModel()) {
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val home = vm.route == VultrRoute.HUB
    BackHandler(enabled = !home) { vm.back() }
    LaunchedEffect(vm) { if (home) vm.refresh() }
    Column(
        Modifier.widthIn(max = Ui.CONTENT_MAX_WIDTH_DP.dp).fillMaxSize()
            .padding(horizontal = Ui.SCREEN_PADDING_DP.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!home) IconButton(onClick = vm::back) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Назад")
            }
            Column(Modifier.weight(1f)) {
                Text(if (home) "VPN AutoInstall" else "Vultr", color = colors.secondary,
                    style = MaterialTheme.typography.labelLarge)
                Text(vm.route.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            }
            if (home) IconButton(onClick = { vm.refresh() }, enabled = !vm.busy) {
                Icon(Icons.Outlined.Refresh, "Обновить", tint = colors.secondary)
            }
            IconButton(onClick = onLock) { Icon(Icons.Outlined.Lock, "Заблокировать") }
        }
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.secondary)
        vm.error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodyMedium) }
        key(vm.route) {
            when (vm.route) {
                VultrRoute.HUB -> VultrHubScreen(vm, jobs.filter { it.accountId == vm.accountId })
                VultrRoute.INSPECTOR -> vm.selected?.let { VpsInspectorScreen(vm, it, jobs) }
                VultrRoute.WIZARD -> VpsWizardScreen(vm)
                VultrRoute.PROGRESS -> {
                    val job = jobs.firstOrNull { it.jobId == vm.currentJobId }
                    if (job != null) DeployProgressScreen(vm, job, onQr)
                    else CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Detail(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Pill(text: String, tint: Color = MaterialTheme.colorScheme.secondary) {
    Surface(color = tint.copy(alpha = 0.12f), shape = MaterialTheme.shapes.small) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = tint,
            style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VultrSheet(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

@Composable
internal fun VultrHubScreen(vm: VultrViewModel, jobs: List<ProvisionJobEntity>) {
    var adding by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val filtered = vm.filtered()
    val pending = jobs.filter { it.state !in setOf(ProvisionJobState.DONE, ProvisionJobState.CANCELLED) }
    val showJobs = pending + jobs.filter { it.state == ProvisionJobState.DONE }.take(1)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 100.dp),
        ) {
            if (vm.accounts.isEmpty()) {
                if (!vm.busy) item {
                    Panel {
                        Icon(Icons.Outlined.CloudQueue, null, tint = colors.secondary, modifier = Modifier.size(36.dp))
                        Text("Подключите Vultr", style = MaterialTheme.typography.titleLarge)
                        Detail("Добавьте API-ключ для управления VPS. Ключ хранится только в зашифрованном хранилище.")
                        Button(onClick = { adding = true }) { Text("Добавить аккаунт") }
                    }
                }
            } else {
                item {
                    val balance = vm.info?.balance
                    Column(
                        Modifier.fillMaxWidth().background(
                            Brush.linearGradient(listOf(colors.secondaryContainer, colors.primaryContainer)),
                            MaterialTheme.shapes.large,
                        ).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(vm.accounts[vm.accountId].orEmpty(), Modifier.weight(1f), color = colors.secondary)
                            TextButton(onClick = { adding = true }, enabled = !vm.busy) { Text("+ Аккаунт") }
                        }
                        Text(if (balance != null && balance < 0) "Кредит" else "Баланс")
                        Text(money(balance?.let { abs(it) }), style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold)
                        Text("Текущие расходы: ${money(vm.info?.pendingCharges)}   ·   VPS: ${vm.instances.size}",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (vm.accounts.size > 1) item { AccountPicker(vm) }
                items(showJobs, key = { "job:${it.jobId}" }) { job ->
                    Panel(Modifier.clickable { vm.progress(job.jobId) }) {
                        Text("${job.hostname} · ${protocolLabel(job.protocol)}", style = MaterialTheme.typography.titleMedium)
                        Text(job.progress(), color = if (job.state == ProvisionJobState.FAILED) colors.error else colors.primary)
                    }
                }
                item {
                    OutlinedTextField(
                        vm.search, { vm.search = it }, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("Имя, IP или регион") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        trailingIcon = {
                            Box {
                                IconButton(onClick = { sorting = true }) {
                                    Icon(Icons.AutoMirrored.Outlined.Sort, "Сортировка: ${vm.sort.title}")
                                }
                                DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                                    InstanceSort.entries.forEach { option ->
                                        DropdownMenuItem(text = { Text(option.title) }, onClick = {
                                            vm.sort = option
                                            sorting = false
                                        })
                                    }
                                }
                            }
                        },
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InstanceFilter.entries.forEach { item ->
                            FilterChip(vm.filter == item, { vm.filter = item }, label = { Text(item.title) })
                        }
                    }
                }
                if (filtered.isEmpty() && !vm.busy) item {
                    Detail(if (vm.instances.isEmpty()) "На аккаунте пока нет VPS." else "Ничего не найдено.")
                }
                items(filtered, key = { it.id }) { server -> InstanceCard(vm, server) }
            }
        }
        if (vm.info != null) ExtendedFloatingActionButton(
            text = { Text("Создать VPS") },
            icon = { Icon(Icons.Outlined.Add, null) },
            onClick = vm::openWizard,
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 16.dp),
            containerColor = colors.secondary, contentColor = colors.onSecondary,
        )
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var key by remember { mutableStateOf("") }
        VultrSheet("Аккаунт Vultr", { adding = false }) {
            Detail("Разрешите ваш IP в Vultr Access Control. Ключ будет проверен перед сохранением.")
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Название") }, singleLine = true)
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API-ключ") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Button(
                onClick = {
                    vm.addAccount(name, SecretString(key))
                    key = ""
                    adding = false
                },
                modifier = Modifier.fillMaxWidth(), enabled = !vm.busy && key.isNotBlank(),
            ) { Text("Проверить и сохранить") }
        }
    }
}

@Composable
internal fun AccountPicker(vm: VultrViewModel) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        vm.accounts.forEach { (id, name) ->
            FilterChip(vm.accountId == id, { vm.refresh(id) }, label = { Text(name) }, enabled = !vm.busy)
        }
    }
}

@Composable
private fun InstanceCard(vm: VultrViewModel, server: VultrInstance) {
    Panel(Modifier.clickable { vm.inspect(server) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(server.displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            val category = vm.category(server)
            Pill(category.title, when (category) {
                InstanceFilter.PENDING -> Aurora.Warning
                InstanceFilter.SAVED -> Aurora.Success
                else -> MaterialTheme.colorScheme.secondary
            })
        }
        Text(server.mainIp.ifBlank { "Ожидаем IP" }, color = MaterialTheme.colorScheme.primary)
        Detail("${server.region.uppercase()}  ·  ${server.plan}  ·  ${money(vm.price(server))}/мес.")
    }
}
