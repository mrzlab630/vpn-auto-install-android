package com.vpnautoinstall.app.ui.vultr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.lock.IdentityConfirmationGate
import com.vpnautoinstall.app.lock.IdentityError
import com.vpnautoinstall.app.lock.IdentityResult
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
import kotlinx.coroutines.launch

private enum class InspectorSheet { SSH, INSTALL, DESTROY }

// Recovery outlives the composable. A new visit, even to the same VPS, has a new owner.
internal class InspectorNotices(private val key: InstanceKey, private var toast: AppToastState?) {
    private var shownId: Long? = null

    fun show(target: InstanceKey, text: String) {
        if (target != key) return
        val owner = toast ?: return
        owner.show(text, ToastTone.OK)
        shownId = owner.current?.id
    }

    fun close() {
        shownId?.let { toast?.dismiss(it) }
        toast = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VpsInspectorScreen(
    vm: VultrViewModel,
    server: VultrInstance,
    jobs: List<ProvisionJobEntity>,
    documents: VaultDocuments,
    revision: Int,
    onVaultChanged: () -> Unit,
    onQr: (String, Int) -> Unit,
    identityGate: IdentityConfirmationGate,
    isUnlocked: () -> Boolean,
) {
    val instance = InstanceKey(vm.accountId, server.id)
    var sheet by remember(instance) { mutableStateOf<InspectorSheet?>(null) }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val toast = LocalAppToast.current
    val notices = remember(instance, toast) { InspectorNotices(instance, toast) }
    val scope = rememberCoroutineScope()
    var destroyError by remember(instance) { mutableStateOf<String?>(null) }
    val confirming by identityGate.pending.collectAsState()
    DisposableEffect(notices) {
        onDispose {
            notices.close()
            identityGate.cancelPending()
        }
    }
    LaunchedEffect(vm.accountId, server.id, revision) { vm.refreshLibrary() }
    val cloud = CloudRef(vm.accountId, server).cloud
    val linked = vm.linked(server)
    val ssh = linked.firstOrNull { it.hasSsh }
    val record = ssh ?: linked.firstOrNull()
    val library = linked.map { it.protocol }
    val pending = jobs.pendingFor(vm.accountId, server.id)
    val canDestroy = !vm.busy && pending == null && confirming == null && server.hostname.isNotBlank()
    val ready = !vm.busy && server.ready(false)
    val profiles = linked.filter { it.profiles.isNotEmpty() }
    val readProfiles = { vm.recoverProfiles(onVaultChanged, notices::show) }
    val importProfiles = { documents.launchImportFor(ImportLink(cloud, server.mainIp, server.ipv6)) }
    val install = { sheet = InspectorSheet.INSTALL }
    val configure = { sheet = InspectorSheet.SSH }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(bottom = KitTokens.SectionGap),
        verticalArrangement = Arrangement.spacedBy(KitTokens.ListGap),
    ) {
        VpsHeroCard(server, vm.price(server), vm.checkedFlag(server))
        if (pending != null) {
            ObsidianCard(onClick = { vm.progress(pending.jobId) }) {
                StatusPill(pending.progress(), if (pending.state == ProvisionJobState.FAILED) Tone.BAD else Tone.INFO)
            }
        }
        ObsidianCard {
            SectionHeader("Профили VPN") {
                if (profiles.isNotEmpty()) {
                    if (ssh != null) {
                        TextButton(onClick = readProfiles, enabled = ready) { Text("Считать") }
                    } else if (pending == null) {
                        TextButton(onClick = install, enabled = ready) { Text("+ VPN") }
                    }
                }
            }
            if (profiles.isEmpty()) {
                Detail("Сохранённых профилей пока нет.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap),
                    verticalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
                    TonalPillButton(if (ssh != null) "Считать с VPS" else "Настроить SSH",
                        onClick = if (ssh != null) readProfiles else configure, enabled = ready)
                    TextButton(onClick = importProfiles, enabled = !vm.busy) { Text("Импорт с ПК") }
                    if (pending == null) {
                        TextButton(onClick = install, enabled = ready) { Text("Установить VPN") }
                    }
                }
            } else {
                Column {
                    profiles.forEachIndexed { recordIndex, item ->
                        item.profiles.forEachIndexed { index, name ->
                            key(item.id, index) {
                                if (recordIndex > 0 || index > 0) RuleDivider()
                                CompactVpnProfileRow(item.id, index, protocolLabel(item.protocol), name, vm::profileUri) {
                                    onQr(item.id, it)
                                }
                            }
                        }
                    }
                }
                Text("Ссылки и QR-коды дают доступ к VPN. Передавайте их только доверенным людям.",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        vm.error?.let { ErrorBanner(it) }
        DiagnosticsPanel(
            vm.diagnostics, vm.checking, ready,
            "Проверить блокировку", vm::checkBlocking,
        )
        ObsidianCard {
            SectionHeader("Управление VPS")
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (ssh != null) "SSH настроен" else "SSH не настроен",
                    Modifier.padding(vertical = KitTokens.RowGap), style = MaterialTheme.typography.bodyMedium)
                TonalPillButton(if (ssh != null) "Проверить SSH" else "Настроить SSH",
                    onClick = configure, enabled = ready)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap),
                verticalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
                if (pending == null) {
                    TonalPillButton("Установить VPN", onClick = install, enabled = ready)
                }
                TonalPillButton("Найти службы", onClick = { vm.detect() }, enabled = ready)
                if (ssh != null) {
                    TonalPillButton("Считать профили", onClick = readProfiles, enabled = ready)
                }
                TonalPillButton("Импорт с ПК", onClick = importProfiles, enabled = !vm.busy)
            }
            vm.detection?.let { report ->
                val found = report.services.filter { (kind, status) ->
                    kind.id !in library && (status.configPresent || status.unitPresent || status.active)
                }
                if (found.isEmpty()) Detail("Другие службы не обнаружены.")
                found.forEach { (kind, status) ->
                    val state = if (status.active) "работает" else "остановлена"
                    val ports = status.listeningPorts.joinToString()
                    Detail("${kind.displayLabel} · $state" + if (ports.isBlank()) "" else " · $ports")
                }
            }
        }
        destroyError?.let { ErrorBanner(it) }
        DangerPillButton(
            label = "Уничтожить VPS",
            onClick = { destroyError = null; sheet = InspectorSheet.DESTROY },
            modifier = Modifier.fillMaxWidth(),
            enabled = canDestroy,
        )
        if (server.hostname.isBlank()) Detail("Для удаления необходимо имя хоста в Vultr.")
    }

    val dismiss = { sheet = null }
    when (sheet) {
        InspectorSheet.SSH -> SshAccessSheet(
            record?.host ?: server.mainIp, record?.name ?: server.displayName, record?.id, cloud, dismiss,
        ) {
            dismiss()
            vm.sshSaved(instance, notices::show)
            onVaultChanged()
        }
        InspectorSheet.INSTALL -> {
            var vpn by remember { mutableStateOf(VpnDraft()) }
            FormSheet("Установить протокол", dismiss) {
                Detail("${server.displayName} · ${server.mainIp}. Новый VPS не покупается.")
                VpnFields(vpn) { vpn = it }
                PrimaryPillButton("Начать установку", onClick = { dismiss(); vm.install(vpn) },
                    enabled = vpn.problem() == null && !vm.busy, modifier = Modifier.fillMaxWidth())
            }
        }
        InspectorSheet.DESTROY -> ConfirmActionDialog(
            title = "Уничтожить VPS?",
            confirmLabel = "Подтвердить личность",
            onDismiss = dismiss,
            onConfirm = { typed ->
                dismiss()
                scope.launch {
                    when (val result = identityGate.confirm(
                        context.getString(R.string.destroy_identity_title),
                        context.getString(R.string.destroy_identity_subtitle, server.displayName),
                    )) {
                        IdentityResult.Verified -> if (
                            VpsDestroyGuard.canExecute(typed, server.hostname, server.id, vm.selected?.id, isUnlocked()) &&
                            !vm.busy && vm.selected?.hostname == server.hostname &&
                            vm.route == VultrRoute.INSPECTOR && vm.accountId == cloud.accountId &&
                            vm.jobs.value.pendingFor(vm.accountId, server.id) == null
                        ) {
                            vm.destroy(typed)
                        } else {
                            destroyError = STALE_DESTROY_MESSAGE
                        }
                        IdentityResult.Cancelled -> Unit
                        is IdentityResult.Failed -> destroyError = when (result.error) {
                            IdentityError.LOCKOUT -> "Слишком много попыток. Попробуйте позже."
                            IdentityError.LOCKOUT_PERMANENT -> "Биометрия заблокирована. Разблокируйте устройство кодом."
                            IdentityError.NO_HARDWARE -> context.getString(R.string.auth_setup)
                            IdentityError.TIMEOUT -> "Время подтверждения истекло. Повторите попытку."
                            IdentityError.UNAVAILABLE, IdentityError.UNKNOWN -> context.getString(R.string.auth_unavailable)
                        }
                    }
                }
            },
            destructive = true,
            requireExactText = server.hostname,
            enabled = canDestroy,
        ) {
            Text("${server.displayName} · ${server.mainIp}", color = colors.error)
            Text("Vultr безвозвратно удалит сервер и все данные на его дисках. Локальные записи останутся.")
            Detail("Введите точное имя хоста с учётом регистра, затем подтвердите удаление на устройстве.")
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
