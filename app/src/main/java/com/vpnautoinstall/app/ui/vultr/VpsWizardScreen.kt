package com.vpnautoinstall.app.ui.vultr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.theme.Aurora
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.util.displayLabel

@Composable
internal fun VpsWizardScreen(vm: VultrViewModel) {
    val draft = vm.wizard
    val plan = vm.available.firstOrNull { it.id == draft.plan }
    val image = vm.images.firstOrNull { it.id == draft.osId }
    val region = vm.regions.firstOrNull { it.id == draft.region }
    var confirm by remember { mutableStateOf(false) }
    key(draft.step) {
        Column(
            Modifier.imePadding().verticalScroll(rememberScrollState()).padding(bottom = KitTokens.SectionGap),
            verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
        ) {
            vm.error?.let { ErrorBanner(it) }
            StepProgressCard(listOf("Аккаунт", "Сервер", "VPN"), draft.step, title = "Заказ VPS")
            when (draft.step) {
                1 -> {
                    ObsidianCard {
                        SectionHeader("Аккаунт для оплаты")
                        AccountPicker(vm)
                        val balance = vm.info?.balance
                        Text((if ((balance ?: 0.0) < 0) "Кредит" else "Баланс") +
                            "  ·  " + money(balance?.let { kotlin.math.abs(it) }))
                        Detail("Оплата начнётся только после подтверждения заказа на последнем шаге.")
                    }
                    Button(onClick = vm::loadCatalog, enabled = !vm.busy && vm.info != null,
                        modifier = Modifier.fillMaxWidth()) { Text("Выбрать сервер") }
                }
                2 -> {
                    ObsidianCard {
                        OutlinedTextField(draft.hostname, { vm.wizard = draft.copy(hostname = it) },
                            Modifier.fillMaxWidth(), singleLine = true, label = { Text("Имя хоста") },
                            isError = !draft.validHost())
                        if (!draft.validHost()) Detail("1–63 латинские буквы, цифры и дефисы внутри имени.")
                        Selection("Регион", region?.city.orEmpty(), vm.regions, !vm.busy,
                            { "${it.city} · ${it.country} (${it.id})" }, { vm.chooseRegion(it.id) })
                        Selection("Тариф", plan?.let { "${it.id} · ${money(it.monthlyCost)}/мес." }.orEmpty(),
                            vm.available, !vm.busy, { "${it.id} · ${money(it.monthlyCost)}/мес." },
                            { vm.wizard = draft.copy(plan = it.id) })
                        if (plan != null) Detail("${plan.vcpuCount} vCPU  ·  ${plan.ram} МБ RAM  ·  ${plan.disk} ГБ SSD")
                        Selection("ОС", image?.name.orEmpty(), vm.images, !vm.busy, { it.name },
                            { vm.wizard = draft.copy(osId = it.id) })
                        InlineToggleRow("Включить IPv6", draft.ipv6) { vm.wizard = draft.copy(ipv6 = it) }
                        InlineToggleRow("Новый SSH-ключ Ed25519", draft.sshKey) { vm.wizard = draft.copy(sshKey = it) }
                        Detail(if (draft.sshKey) "Закрытый ключ останется в хранилище."
                            else "Пароль root от Vultr будет сохранён в хранилище.")
                    }
                    Button(onClick = { vm.wizard = draft.copy(step = 3) }, modifier = Modifier.fillMaxWidth(),
                        enabled = !vm.busy && draft.validHost() && plan != null && region != null && image != null) {
                        Text("Настроить VPN")
                    }
                }
                3 -> {
                    ObsidianCard {
                        VpnFields(draft.vpn) { vm.wizard = draft.copy(vpn = it) }
                    }
                    Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth(),
                        enabled = !vm.busy && draft.vpn.problem() == null && plan != null) {
                        Text("Проверить заказ  ·  ${money(plan?.monthlyCost)}/мес.")
                    }
                }
            }
        }
    }
    if (confirm && plan != null && image != null && region != null) {
        ConfirmActionDialog(
            title = "Подтвердите покупку",
            confirmLabel = "Купить VPS за ${money(plan.monthlyCost)}/мес.",
            onDismiss = { confirm = false },
            onConfirm = { confirm = false; vm.purchase() },
            dismissLabel = "Вернуться к настройкам",
            enabled = !vm.busy,
        ) {
            Text("${money(plan.monthlyCost)} / месяц", style = MaterialTheme.typography.headlineMedium,
                color = Aurora.Warning)
            Text("${vm.accounts[vm.accountId]}  ·  ${draft.hostname}")
            Detail("${region.city}  ·  ${plan.id}  ·  ${image.name}")
            Detail("${draft.vpn.kind.displayLabel}  ·  IPv6: " + if (draft.ipv6) "вкл" else "выкл")
            StatusPill("Backups: выкл · DDoS: выкл", Tone.CLOUD)
            Text("Vultr начнёт начислять плату с момента создания. Отмена установки VPN не удалит VPS.")
        }
    }
}

@Composable
private fun <T> Selection(
    label: String,
    current: String,
    options: List<T>,
    enabled: Boolean,
    text: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled && options.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${current.ifEmpty { "—" }}  ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 360.dp)) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(text(option)) }, onClick = {
                    open = false
                    onSelect(option)
                })
            }
        }
    }
}

@Composable
internal fun VpnFields(draft: VpnDraft, change: (VpnDraft) -> Unit) {
    ProtocolSelector(draft.kind) { kind ->
        change(when (kind) {
            VpnProtocol.HYSTERIA2 -> VpnDraft()
            VpnProtocol.VLESS_REALITY -> VpnDraft(kind, "www.microsoft.com")
            VpnProtocol.NAIVEPROXY -> VpnDraft(kind, "", true)
        })
    }
    if (draft.kind == VpnProtocol.HYSTERIA2) {
        InlineToggleRow("Сертификат ACME", draft.acme) {
            change(draft.copy(acme = it, domain = if (it) "" else "www.example.com"))
        }
    }
    val label = when {
        draft.kind == VpnProtocol.VLESS_REALITY -> "Донор REALITY / SNI"
        draft.acme -> "Ваш домен"
        else -> "Имя в самоподписанном сертификате"
    }
    OutlinedTextField(draft.domain, { change(draft.copy(domain = it)) }, Modifier.fillMaxWidth(),
        singleLine = true, label = { Text(label) })
    if (draft.acme) {
        OutlinedTextField(draft.email, { change(draft.copy(email = it)) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Почта ACME") })
        Detail("После запуска VPS настройте DNS автоматически в Vultr или вручную.")
    }
    draft.problem()?.let { ErrorBanner(it) }
}
