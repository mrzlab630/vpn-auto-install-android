package com.vpnautoinstall.app.ui.vultr

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnautoinstall.app.provisioning.ProvisionJobEntity
import com.vpnautoinstall.app.provisioning.ProvisionJobState.*
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.core.util.protocolLabel

@Composable
internal fun DeployProgressScreen(vm: VultrViewModel, job: ProvisionJobEntity, onQr: (String) -> Unit) {
    val active by vm.active.collectAsStateWithLifecycle()
    val logs by vm.logs.collectAsStateWithLifecycle()
    val running = job.jobId in active
    val terminal = job.state == DONE || job.state == CANCELLED
    val dns = job.state == DNS_WAIT && !job.dnsConfirmed
    var showDns by remember(job.jobId, dns) { mutableStateOf(dns) }
    var expanded by remember { mutableStateOf(false) }
    val stages = listOf("Создание VPS", "Запуск и адреса", "DNS для ACME", "Подключение SSH", "Установка VPN", "Готово")
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(bottom = KitTokens.SectionGap),
        verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
    ) {
        vm.error?.let { ErrorBanner(it) }
        StepProgressCard(
            steps = stages,
            current = job.step(),
            title = job.state.title,
            done = job.state == DONE,
            failed = job.state == FAILED,
            cancelled = job.state == CANCELLED,
            skipped = if (job.usesAcme) emptySet() else setOf(3),
        )
        ObsidianCard {
            SectionHeader(job.hostname)
            Detail(protocolLabel(job.protocol))
            if (job.ipv4.isNotEmpty()) KeyValueCopyRow("IPv4", job.ipv4)
            if (job.ipv6.isNotEmpty()) KeyValueCopyRow("IPv6", job.ipv6)
            job.error?.let { ErrorBanner(it) }
        }
        if (!running && !terminal) {
            val fingerprint = job.pendingFingerprint
            when {
                dns -> Button(onClick = { showDns = true }, modifier = Modifier.fillMaxWidth()) { Text("Настроить DNS") }
                fingerprint != null -> ObsidianCard {
                    SectionHeader("Подтверждение SSH")
                    Detail("Сверьте отпечаток ключа ${job.ipv4} с консолью Vultr перед первым входом.")
                    Text(fingerprint, fontFamily = FontFamily.Monospace)
                    Button(onClick = { vm.resume(fingerprint = fingerprint) }, enabled = !vm.busy) {
                        Text("Доверять этому ключу")
                    }
                }
                else -> Button(onClick = { vm.resume() }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (job.purchaseAttempted && job.instanceId == null) "Повторить сверку" else "Продолжить")
                }
            }
            TextButton(onClick = vm::cancel, enabled = !vm.busy) { Text("Отменить установку · VPS останется") }
        }
        ObsidianCard {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Свернуть журнал" else "Журнал установки")
            }
            if (expanded) {
                val lines = logs[job.jobId].orEmpty()
                if (lines.isEmpty()) Detail("Нет записей в текущем сеансе.")
                else Text(lines.joinToString("\n"), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        ServicePreview(job, running)
        if (job.state == DONE) Button(onClick = { onQr(job.jobId) }, modifier = Modifier.fillMaxWidth()) {
            Text("Показать QR")
        }
        if (terminal) Button(onClick = vm::back, modifier = Modifier.fillMaxWidth()) { Text("К серверам Vultr") }
    }
    if (showDns && dns && !running) {
        FormSheet("ACME · DNS", { showDns = false }) {
            SectionHeader(job.domain)
            Detail("Укажите эти записи у провайдера DNS или разрешите обновление зоны в Vultr.")
            KeyValueCopyRow("A", job.ipv4)
            if (job.ipv6.isNotEmpty()) KeyValueCopyRow("AAAA", job.ipv6)
            job.error?.let { ErrorBanner(it) }
            Button(onClick = { showDns = false; vm.resume(autoDns = true) },
                enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) { Text("Обновить DNS в Vultr") }
            OutlinedButton(onClick = { showDns = false; vm.resume(autoDns = false) },
                enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) { Text("Настроено вручную · проверить") }
        }
    }
}

@Composable
private fun ServicePreview(job: ProvisionJobEntity, running: Boolean) {
    val context = LocalContext.current
    var notifications by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifications = it }
    ObsidianCard {
        StatusPill(if (running) "Служба работает" else "Служба остановлена", if (running) Tone.OK else Tone.WARN)
        SectionHeader("VPN AutoInstall · Vultr")
        Detail(job.progress())
        if (!notifications && Build.VERSION.SDK_INT >= 33) {
            TextButton(onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("Включить уведомления")
            }
        }
    }
}
