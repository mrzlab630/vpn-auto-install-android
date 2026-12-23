package com.vpnautoinstall.app.ui.vultr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.vpnautoinstall.app.provisioning.ProvisionJobEntity
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.diagnostics.DiagnosticsPanel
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
        Modifier.verticalScroll(rememberScrollState()).padding(bottom = KitTokens.SectionGap),
        verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
    ) {
        vm.error?.let { ErrorBanner(it) }
        ObsidianCard {
            SectionHeader(server.displayName)
            StatusPill("${server.status}  ·  ${server.region.uppercase()}  ·  ${money(vm.price(server))}/мес.", Tone.CLOUD)
            Detail("${server.plan}  ·  ${server.os}")
            Text("${server.vcpuCount} vCPU  ·  ${server.ram} МБ RAM  ·  ${server.disk} ГБ SSD")
            HorizontalDivider()
            KeyValueCopyRow("IPv4", server.mainIp)
            KeyValueCopyRow("IPv6", server.ipv6)
            KeyValueCopyRow("ID", server.id)
        }
        DiagnosticsPanel(
            vm.diagnostics, vm.checking, !vm.busy && server.ready(false),
            "Проверить блокировку", vm::checkBlocking,
        )
        ObsidianCard {
            SectionHeader("Прокси на VPS")
            StatusPill("В библиотеке", Tone.OK)
            if (library.isEmpty()) Detail("Сохранённых подключений нет.")
            library.forEach { id -> Text(protocolLabel(id)) }
            StatusPill("Вне библиотеки", Tone.CLOUD)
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
            FormSheet("Установить протокол", dismiss) {
                Detail("${server.displayName} · ${server.mainIp}. Новый VPS не покупается.")
                VpnFields(vpn) { vpn = it }
                Button(onClick = { dismiss(); vm.install(vpn) }, enabled = vpn.problem() == null && !vm.busy,
                    modifier = Modifier.fillMaxWidth()) { Text("Начать установку") }
            }
        }
        InspectorSheet.WARNING -> ConfirmActionDialog(
            title = "Уничтожить VPS? · 1/2",
            confirmLabel = "Продолжить",
            onDismiss = dismiss,
            onConfirm = { sheet = InspectorSheet.DESTROY },
            destructive = true,
            enabled = !vm.busy && pending == null && server.hostname.isNotBlank(),
        ) {
            Text("${server.displayName}  ·  ${server.mainIp}", color = colors.error)
            Text("Vultr безвозвратно удалит сервер, его диски и все установленные протоколы.")
            Detail("Записи в локальной библиотеке останутся. Откат операции невозможен.")
        }
        InspectorSheet.DESTROY -> ConfirmActionDialog(
            title = "Подтверждение · 2/2",
            confirmLabel = "Уничтожить VPS в Vultr",
            onDismiss = dismiss,
            onConfirm = { typed -> dismiss(); vm.destroy(typed) },
            destructive = true,
            requireExactText = server.hostname,
            enabled = !vm.busy && pending == null,
        ) {
            Text("Введите точное имя хоста с учётом регистра:")
        }
        null -> Unit
    }
    vm.hostChallenge?.let { fingerprint ->
        ConfirmActionDialog(
            title = "Проверьте ключ SSH",
            confirmLabel = "Доверять этому ключу",
            onDismiss = { vm.hostChallenge = null },
            onConfirm = { vm.detect(fingerprint) },
            enabled = !vm.busy,
        ) {
            Detail("Сверьте отпечаток ключа ${server.mainIp} с консолью Vultr.")
            Text(fingerprint)
        }
    }
}
