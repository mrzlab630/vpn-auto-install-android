package com.vpnautoinstall.app.ui.ssh

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.settings.SecretField
import com.vpnautoinstall.core.model.CloudMeta
import com.vpnautoinstall.core.model.ProxyType
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import kotlinx.coroutines.launch

@Composable
internal fun SshAccessSheet(
    host: String,
    name: String,
    recordId: String?,
    cloud: CloudMeta?,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val container = (LocalContext.current.applicationContext as VpnAutoInstallApp).container
    val controller = remember(host, recordId, cloud) { SshAccessController(container, host, name, recordId, cloud) }
    val scope = rememberCoroutineScope()
    var fields by remember(controller) { mutableStateOf<SshForm?>(null) }
    var outcome by remember(controller) { mutableStateOf<SshCheck?>(null) }
    var busy by remember(controller) { mutableStateOf(false) }
    var failed by remember(controller) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(controller, attempt) {
        failed = false
        runCatchingNonCancellation { controller.load() }
            .onSuccess { fields = SshForm(it) }.onFailure { failed = true }
    }
    DisposableEffect(controller) { onDispose { controller.invalidate() } }

    fun edit(form: SshForm) {
        if (!busy) {
            controller.invalidate()
            outcome = null
            fields = form
        }
    }
    fun checkAccess(approved: String? = null) {
        val form = fields ?: return
        if (busy || (outcome as? SshCheck.Challenge)?.actualFingerprint != approved) return
        busy = true
        outcome = null
        scope.launch {
            try {
                outcome = controller.check(form, approved)
            } finally {
                busy = false
            }
        }
    }
    fun save() {
        val form = fields ?: return
        if (busy || outcome !is SshCheck.Verified) return
        busy = true
        scope.launch {
            runCatchingNonCancellation { controller.save(form) }
                .onSuccess { id ->
                    fields = null
                    outcome = null
                    onSaved(id)
                }.onFailure {
                    controller.invalidate()
                    outcome = SshCheck.Failed("Не удалось сохранить доступ. Проверьте подключение ещё раз.")
                }
            busy = false
        }
    }

    FormSheet("Доступ SSH", onDismiss) {
        Detail("$name · $host")
        val form = fields
        when {
            failed -> ErrorBanner("Не удалось прочитать данные SSH.") { attempt++ }
            form == null -> CircularProgressIndicator()
            else -> {
                SshFields(form, controller, !busy, ::edit)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                when (val state = outcome) {
                    is SshCheck.Challenge -> ObsidianCard(high = true) {
                        SectionHeader("Проверьте ключ сервера")
                        Detail("${state.host}:${state.port} · ${state.algorithm}")
                        Text(state.actualFingerprint, fontFamily = FontFamily.Monospace)
                        Detail("Сверьте отпечаток с консолью сервера. Подтверждённый ключ будет сохранён на устройстве.")
                        Button(onClick = { checkAccess(state.actualFingerprint) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) { Text("Доверять и проверить") }
                        TextButton(onClick = { outcome = null }) { Text("Отмена") }
                    }
                    is SshCheck.Verified -> StatusPill("Доступ SSH подтверждён", Tone.OK)
                    is SshCheck.Failed -> ErrorBanner(state.message)
                    null -> Unit
                }
                if (outcome !is SshCheck.Challenge) {
                    OutlinedButton(onClick = { checkAccess() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Проверить SSH")
                    }
                }
                Button(onClick = ::save, enabled = !busy && outcome is SshCheck.Verified, modifier = Modifier.fillMaxWidth()) {
                    Text("Сохранить доступ SSH")
                }
            }
        }
    }
}

@Composable
private fun SshFields(form: SshForm, controller: SshAccessController, enabled: Boolean, edit: (SshForm) -> Unit) {
    val summary = form.summary
    @Composable fun field(label: String, value: String, number: Boolean = false, change: (String) -> Unit) {
        OutlinedTextField(
            value, change, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
        )
    }
    field("Пользователь SSH", form.user) { edit(form.copy(user = it)) }
    field("Порт SSH", form.port, true) { edit(form.copy(port = it)) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
        SshMode.entries.forEach { mode ->
            if (mode != SshMode.EXISTING || summary.hasPassword || summary.hasKey) {
                FilterChip(form.mode == mode, { edit(form.copy(mode = mode, password = SecretString(""))) },
                    label = { Text(mode.label) }, enabled = enabled)
            }
        }
    }
    when (form.mode) {
        SshMode.EXISTING -> Detail(if (summary.hasKey) "Сохранённый ключ SSH" else "Сохранённый пароль SSH")
        SshMode.PASSWORD -> {
            SecretField("Пароль SSH", form.password.reveal(), enabled) { edit(form.copy(password = SecretString(it))) }
            if (summary.hasPassword) Detail("Оставьте поле пустым, чтобы использовать сохранённый пароль.")
        }
        SshMode.KEY -> {
            var keys by remember(controller) { mutableStateOf<SshKeysState?>(null) }
            var retry by remember { mutableIntStateOf(0) }
            LaunchedEffect(controller, retry) { keys = controller.keys() }
            val state = keys
            when {
                state == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                state.failed -> ErrorBanner("Не удалось прочитать ключи SSH.") { retry++ }
                state.keys.isEmpty() -> Detail("Создайте ключ в разделе «Настройки» → «SSH-ключи».")
                else -> state.keys.forEach { (id, label) ->
                    FilterChip(form.keyId == id, { edit(form.copy(keyId = id)) }, label = { Text(label) }, enabled = enabled)
                }
            }
        }
    }
    InlineToggleRow("Свой прокси", form.useProxy,
        subtitle = if (summary.globalProxy && !form.useProxy) "Используется общий прокси хранилища." else null,
        enabled = enabled) { edit(form.copy(useProxy = it, proxyPassword = SecretString(""))) }
    if (form.useProxy) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
            ProxyType.entries.forEach { type ->
                FilterChip(form.proxyType == type, { edit(form.copy(proxyType = type)) },
                    label = { Text(type.name) }, enabled = enabled)
            }
        }
        field("Адрес прокси", form.proxyHost) { edit(form.copy(proxyHost = it)) }
        field("Порт прокси", form.proxyPort, true) { edit(form.copy(proxyPort = it)) }
        field("Логин прокси (необязательно)", form.proxyUser) { edit(form.copy(proxyUser = it)) }
        SecretField("Пароль прокси", form.proxyPassword.reveal(), enabled) {
            edit(form.copy(proxyPassword = SecretString(it)))
        }
        if (summary.proxy?.hasPassword == true) Detail("Для того же прокси и логина можно оставить пароль пустым.")
    }
}
