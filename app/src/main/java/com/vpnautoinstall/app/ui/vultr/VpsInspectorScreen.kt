package com.vpnautoinstall.app.ui.vultr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import com.vpnautoinstall.app.provisioning.ProvisionJobEntity
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.app.ui.ImportLink
import com.vpnautoinstall.app.ui.VaultDocuments
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.diagnostics.CloudRef
import com.vpnautoinstall.app.ui.diagnostics.DiagnosticsPanel
import com.vpnautoinstall.app.ui.ssh.SshAccessSheet
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.util.displayLabel
import com.vpnautoinstall.core.util.protocolLabel

private enum class InspectorSheet { SSH, INSTALL, WARNING, DESTROY }

@Composable
internal fun VpsInspectorScreen(
    vm: VultrViewModel,
    server: VultrInstance,
    jobs: List<ProvisionJobEntity>,
    documents: VaultDocuments,
    revision: Int,
    onVaultChanged: () -> Unit,
    onQr: (String, Int) -> Unit,
) {
    var sheet by remember(server.id) { mutableStateOf<InspectorSheet?>(null) }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(vm.accountId, server.id, revision) { vm.refreshLibrary() }
    val cloud = CloudRef(vm.accountId, server).cloud
    val linked = vm.linked(server)
    val ssh = linked.firstOrNull { it.hasSsh }
    val record = ssh ?: linked.firstOrNull()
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
        ObsidianCard {
            SectionHeader("Доступ SSH")
            if (ssh == null) Detail("Укажите пароль или ключ SSH и сверьте отпечаток, чтобы считать профили.")
            else StatusPill("Данные SSH сохранены", Tone.OK)
            OutlinedButton(onClick = { sheet = InspectorSheet.SSH },
                enabled = !vm.busy && server.ready(false), modifier = Modifier.fillMaxWidth()) {
                Text(if (ssh == null) "Настроить доступ SSH" else "Проверить SSH")
            }
            Detail("Профили считываются без изменения настроек и служб на VPS.")
            Button(onClick = { vm.recoverProfiles(onVaultChanged) },
                enabled = !vm.busy && server.ready(false) && ssh != null, modifier = Modifier.fillMaxWidth()) {
                Text("Считать профили с VPS")
            }
            OutlinedButton(onClick = { documents.launchImportFor(ImportLink(cloud, server.mainIp, server.ipv6)) },
                enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) { Text("Импортировать с ПК") }
            vm.savedNotice?.let { StatusPill(it, Tone.OK) }
        }
        linked.filter { it.profiles.isNotEmpty() }.forEach { item ->
            key(item.id) {
                ProfileActionsCard(item.id, item.profiles, vm::profileUri, { onQr(item.id, it) }, protocolLabel(item.protocol))
            }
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
        InspectorSheet.SSH -> SshAccessSheet(
            record?.host ?: server.mainIp, record?.name ?: server.displayName, record?.id, cloud, dismiss,
        ) {
            dismiss()
            vm.sshSaved()
            onVaultChanged()
        }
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
    vm.hostChallenge?.let { challenge ->
        ConfirmActionDialog(
            title = "Проверьте ключ SSH",
            confirmLabel = "Доверять этому ключу",
            onDismiss = { vm.hostChallenge = null },
            onConfirm = { vm.detect(challenge) },
            enabled = !vm.busy,
        ) {
            Detail("Сверьте ключ ${challenge.host}:${challenge.port} · ${challenge.algorithm} с консолью Vultr.")
            Text(challenge.actualFingerprint, fontFamily = FontFamily.Monospace)
        }
    }
}
