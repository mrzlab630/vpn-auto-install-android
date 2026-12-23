package com.vpnautoinstall.app.ui.vultr

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.settings.SecretField
import com.vpnautoinstall.core.cloud.AccountInfo
import com.vpnautoinstall.core.cloud.CloudError
import com.vpnautoinstall.core.cloud.VultrClient
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

private class Verified(val info: AccountInfo, val instanceCount: Int?, val key: SecretString)

@Composable
internal fun VultrAccountSheet(
    existing: Boolean,
    dismiss: () -> Unit,
    save: suspend (String?, String, SecretString) -> String,
    onSaved: (String) -> Unit,
) {
    val container = (LocalContext.current.applicationContext as VpnAutoInstallApp).container
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var label by remember { mutableStateOf("") }
    var key by remember { mutableStateOf(SecretString("")) }
    var verified by remember { mutableStateOf<Verified?>(null) }
    var verifying by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(existing) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    fun edit(value: String) {
        key = SecretString(value)
        verified = null
        error = null
        saveError = null
    }
    fun select(id: String?) {
        selected = id
        label = accounts[id].orEmpty()
        edit("")
    }
    if (existing) LaunchedEffect(attempt) {
        loading = true
        failed = false
        runCatchingNonCancellation {
            container.withVault { it.load().vultrAccounts.associate { account -> account.id to account.name } }
        }.onSuccess {
            accounts = it
            select(it.keys.firstOrNull())
        }.onFailure { failed = true }
        loading = false
    }

    fun verify() {
        if (verifying || saving) return
        val candidate = SecretString(key.reveal().trim())
        verified = null
        verifying = true
        error = null
        saveError = null
        scope.launch {
            runCatchingNonCancellation {
                val proxy = container.withVault { it.load().proxy }
                val client = runInterruptible(Dispatchers.IO) { VultrClient(candidate, proxy) }
                val info = runInterruptible(Dispatchers.IO) { client.account() }
                val count = runCatchingNonCancellation {
                    runInterruptible(Dispatchers.IO) { client.listInstances().size }
                }.getOrNull()
                container.lock.requireAccess()
                Verified(info, count, candidate)
            }.onSuccess { verified = it }.onFailure {
                error = (it as? CloudError)?.message ?: "Не удалось проверить ключ. Проверьте сеть, прокси и хранилище."
            }
            verifying = false
        }
    }

    fun commit() {
        val checked = verified ?: return
        if (saving || verifying || checked.key.reveal() != key.reveal().trim()) return
        val name = label.trim().ifBlank { checked.info.name.ifBlank { "Vultr" } }
        saving = true
        saveError = null
        scope.launch {
            runCatchingNonCancellation { save(selected, name, checked.key) }
                .onSuccess {
                    edit("")
                    dismiss()
                    onSaved(it)
                }.onFailure {
                    saveError = "Не удалось сохранить аккаунт. Проверьте доступ к хранилищу и повторите попытку."
                }
            saving = false
        }
    }

    val enabled = !verifying && !saving && !loading && !failed
    FormSheet("Аккаунт Vultr", { if (!saving) dismiss() }) {
        if (failed) ErrorBanner("Не удалось прочитать список аккаунтов.") { attempt++ }
        if (accounts.isNotEmpty()) {
            Detail("Выберите аккаунт для замены ключа или добавьте новый.")
            accounts.forEach { (id, name) ->
                FilterChip(id == selected, { select(id) }, label = { Text(name) }, enabled = enabled)
            }
            FilterChip(selected == null, { select(null) }, label = { Text("+ Новый аккаунт") }, enabled = enabled)
        }
        Detail("Разрешите ваш IP в Vultr Access Control. Проверка не сохраняет ключ.")
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
            label = { Text("Название (необязательно)") })
        SecretField("API-ключ", key.reveal(), enabled, ::edit)
        if (verifying || saving || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { ErrorBanner(it) }
        OutlinedButton(onClick = ::verify, modifier = Modifier.fillMaxWidth(), enabled = enabled && key.reveal().isNotBlank()) {
            Text("Проверить ключ")
        }
        val checked = verified
        if (checked != null) {
            ObsidianCard(high = true) {
                StatusPill("Ключ подтверждён", Tone.OK)
                SectionHeader(checked.info.name.ifBlank { "Vultr" })
                val balance = checked.info.balance
                Text((if (balance < 0) "Кредит: " else "Баланс: ") + money(abs(balance)))
                Detail("Текущие расходы: ${money(checked.info.pendingCharges)} · VPS: ${checked.instanceCount ?: "—"}")
            }
        }
        saveError?.let { ErrorBanner(it) }
        Button(onClick = ::commit, modifier = Modifier.fillMaxWidth(),
            enabled = enabled && checked?.key?.reveal() == key.reveal().trim()) {
            Text("Сохранить аккаунт")
        }
    }
}
