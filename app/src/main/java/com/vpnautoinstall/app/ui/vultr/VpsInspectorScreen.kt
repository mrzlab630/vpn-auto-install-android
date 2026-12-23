package com.vpnautoinstall.app.ui.vultr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.provisioning.ProvisionJobEntity
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.app.ui.diagnostics.DiagnosticsPanel
import com.vpnautoinstall.app.ui.theme.Aurora
import com.vpnautoinstall.app.ui.util.SensitiveClipboard
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.util.displayLabel
import com.vpnautoinstall.core.util.protocolLabel

private enum class InspectorSheet { INSTALL, WARNING, DESTROY }

@Composable
internal fun VpsInspectorScreen(vm: VultrViewModel, server: VultrInstance, jobs: List<ProvisionJobEntity>) {
    var sheet by remember(server.id) { mutableStateOf<InspectorSheet?>(null) }
    val colors = MaterialTheme.colorScheme
    val library = vm.library[server.id].orEmpty()
    val pending = jobs.firstOrNull {
        it.accountId == vm.accountId && it.instanceId == server.id &&
            it.state != ProvisionJobState.CANCELLED && it.state != ProvisionJobState.DONE
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Panel {
            Text(server.displayName, style = MaterialTheme.typography.titleLarge)
            Pill("${server.status}  ·  ${server.region.uppercase()}  ·  ${money(vm.price(server))}/мес.")
            Detail("${server.plan}  ·  ${server.os}")
            Text("${server.vcpuCount} vCPU  ·  ${server.ram} МБ RAM  ·  ${server.disk} ГБ SSD")
            HorizontalDivider()
            CopyRow("IPv4", server.mainIp)
            CopyRow("IPv6", server.ipv6)
            CopyRow("ID", server.id)
        }
        DiagnosticsPanel(
            vm.diagnostics, vm.checking, !vm.busy && server.ready(false),
            "Проверить блокировку", vm::checkBlocking,
        )
        Panel {
            Text("Прокси на VPS", style = MaterialTheme.typography.titleLarge)
            Pill("В библиотеке", Aurora.Success)
            if (library.isEmpty()) Detail("Сохранённых подключений нет.")
            library.forEach { id -> Text(protocolLabel(id)) }
            Pill("Вне библиотеки")
            val report = vm.detection
            if (report == null) {
                Detail("Проверка по SSH только читает список служб, конфигураций и портов.")
            } else {
                val found = report.services.filter { (kind, status) ->
                    kind.id !in library && (status.configPresent || status.unitPresent || status.active)
                }
                if (found.isEmpty()) Detail("Другие службы не обнаружены.")
                found.forEach { (kind, status) ->
                    Text(kind.displayLabel + if (status.active) " · работает" else " · остановлена")
                    if (status.listeningPorts.isNotEmpty()) Detail(status.listeningPorts.joinToString())
                }
            }
            OutlinedButton(onClick = { vm.detect() }, enabled = !vm.busy && server.ready(false),
                modifier = Modifier.fillMaxWidth()) { Text("Обнаружить SSH") }
            if (pending == null) {
                Button(onClick = { sheet = InspectorSheet.INSTALL }, enabled = !vm.busy && server.ready(false),
                    modifier = Modifier.fillMaxWidth()) { Text("Установить протокол") }
            } else {
                Button(onClick = { vm.progress(pending.jobId) }, modifier = Modifier.fillMaxWidth()) {
                    Text(pending.progress())
                }
            }
        }
        TextButton(onClick = { sheet = InspectorSheet.WARNING },
            modifier = Modifier.fillMaxWidth(), enabled = !vm.busy && pending == null && server.hostname.isNotBlank()) {
            Text("Уничтожить VPS", color = colors.error)
        }
        if (server.hostname.isBlank()) Detail("Для удаления необходимо имя хоста в Vultr.")
    }

    val dismiss = { sheet = null }
    when (sheet) {
        InspectorSheet.INSTALL -> {
            var vpn by remember { mutableStateOf(VpnDraft()) }
            VultrSheet("Установить протокол", dismiss) {
                Detail("${server.displayName} · ${server.mainIp}. Новый VPS не покупается.")
                VpnFields(vpn) { vpn = it }
                Button(onClick = { dismiss(); vm.install(vpn) }, enabled = vpn.problem() == null && !vm.busy,
                    modifier = Modifier.fillMaxWidth()) { Text("Начать установку") }
            }
        }
        InspectorSheet.WARNING -> VultrSheet("Уничтожить VPS? · 1/2", dismiss) {
            Text("${server.displayName}  ·  ${server.mainIp}", color = colors.error)
            Text("Vultr безвозвратно удалит сервер, его диски и все установленные протоколы.")
            Detail("Записи в локальной библиотеке останутся. Откат операции невозможен.")
            OutlinedButton(onClick = { sheet = InspectorSheet.DESTROY }, modifier = Modifier.fillMaxWidth()) {
                Text("Продолжить", color = colors.error)
            }
            TextButton(onClick = dismiss) { Text("Отмена") }
        }
        InspectorSheet.DESTROY -> {
            var typed by remember { mutableStateOf("") }
            VultrSheet("Подтверждение · 2/2", dismiss) {
                Text("Введите точное имя хоста с учётом регистра:")
                Text(server.hostname, color = colors.error, style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Имя хоста") },
                    singleLine = true)
                Button(
                    onClick = { dismiss(); vm.destroy(typed) },
                    enabled = !vm.busy && typed == server.hostname && typed.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { Text("Уничтожить VPS в Vultr") }
                TextButton(onClick = dismiss) { Text("Отмена") }
            }
        }
        null -> Unit
    }
    vm.hostChallenge?.let { fingerprint ->
        VultrSheet("Проверьте ключ SSH", { vm.hostChallenge = null }) {
            Detail("Сверьте отпечаток ключа ${server.mainIp} с консолью Vultr.")
            Text(fingerprint)
            Button(onClick = { vm.detect(fingerprint) }) { Text("Доверять этому ключу") }
        }
    }
}

@Composable
internal fun CopyRow(name: String, value: String) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Detail(name)
            Text(value.ifBlank { "—" })
        }
        if (value.isNotBlank()) IconButton(onClick = { SensitiveClipboard.copy(context, value) }) {
            Icon(Icons.Outlined.ContentCopy, "Скопировать $name", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
