package com.vpnautoinstall.app.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.AppContainer
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.theme.Aurora
import com.vpnautoinstall.app.ui.util.SensitiveClipboard
import com.vpnautoinstall.app.ui.vultr.Detail
import com.vpnautoinstall.app.ui.vultr.Panel
import com.vpnautoinstall.app.ui.vultr.VultrSheet
import com.vpnautoinstall.core.cloud.VultrClient
import com.vpnautoinstall.core.crypto.Ed25519Keys
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.VaultSettings
import com.vpnautoinstall.core.model.VultrAccount
import com.vpnautoinstall.core.profile.BackupException
import com.vpnautoinstall.core.profile.DesktopInterop
import com.vpnautoinstall.core.profile.EncryptedBackup
import com.vpnautoinstall.core.ssh.SshPublicInfo
import com.vpnautoinstall.core.ssh.publicInfo
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import com.vpnautoinstall.core.vault.VaultSshKey
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

data class VaultSummary(val servers: Int, val accounts: Int)

@Composable
internal fun VaultSettingsScreen(
    documents: VaultDocuments,
    settings: VaultSettings,
    onSecureScreen: suspend (Boolean) -> Unit,
    onTimeout: suspend (Int) -> Unit,
    loadSummary: suspend () -> VaultSummary,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var showTimeout by remember { mutableStateOf(false) }
    var writeFailed by remember { mutableStateOf(false) }

    fun persist(change: suspend () -> Unit) {
        scope.launch {
            writeFailed = try {
                change()
                false
            } catch (_: IOException) {
                true
            }
        }
    }

    var changed by remember { mutableIntStateOf(0) }
    VaultStatus(loadSummary, documents.revision, changed)
    VaultActions(documents) { changed++ }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.protection), style = MaterialTheme.typography.titleMedium)
        Surface(
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable { showTimeout = true }.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Timer, null, tint = colors.primary)
                    Column {
                        Text(stringResource(R.string.auto_lock), style = MaterialTheme.typography.titleMedium)
                        Text(timeoutText(settings.autoLockSeconds), color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().toggleable(settings.secureScreen, role = Role.Switch) { enabled ->
                        persist { onSecureScreen(enabled) }
                    }.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.VisibilityOff, null, tint = colors.primary)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.secure_screen), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.secure_screen_detail),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Switch(checked = settings.secureScreen, onCheckedChange = null)
                }
            }
        }
        if (writeFailed) Text(stringResource(R.string.prefs_error), color = colors.error)
    }
    if (showTimeout) {
        AlertDialog(
            onDismissRequest = { showTimeout = false },
            title = { Text(stringResource(R.string.timeout_title)) },
            text = {
                Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                    VaultSettings.timeouts.forEach { seconds ->
                        val selected = settings.autoLockSeconds == seconds
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected, role = Role.RadioButton) {
                                    showTimeout = false
                                    persist { onTimeout(seconds) }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected, onClick = null)
                            Text(timeoutText(seconds))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimeout = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun timeoutText(seconds: Int) = when (seconds) {
    0 -> stringResource(R.string.timeout_immediately)
    30 -> stringResource(R.string.timeout_seconds, seconds)
    60 -> stringResource(R.string.timeout_one_minute)
    else -> stringResource(R.string.timeout_minutes, seconds / 60)
}

@Composable
private fun VaultStatus(loadSummary: suspend () -> VaultSummary, revision: Int, changed: Int) {
    var attempt by remember { mutableIntStateOf(0) }
    var summary by remember { mutableStateOf<VaultSummary?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt, revision, changed) {
        failed = false
        try {
            summary = loadSummary()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    val colors = MaterialTheme.colorScheme
    val counts = summary
    val accent = if (failed) colors.error else Aurora.Success
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (counts == null && !failed) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.vault_loading))
            } else {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (failed) colors.errorContainer else Aurora.SuccessContainer,
                ) {
                    Icon(
                        if (failed) Icons.Outlined.ErrorOutline else Icons.Outlined.Security,
                        null,
                        Modifier.padding(12.dp),
                        tint = accent,
                    )
                }
                Column {
                    Text(
                        stringResource(if (failed) R.string.vault_error else R.string.vault_open),
                        color = accent,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (counts != null) {
                        Text(stringResource(R.string.vault_encryption), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(R.string.vault_counts, counts.servers, counts.accounts),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        Text(stringResource(R.string.vault_error_details), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
        }
    }
}

internal enum class DocumentAction(val title: String) {
    BACKUP("Создать бэкап"), RESTORE("Восстановить бэкап"), IMPORT("Импорт с ПК"),
    TXT("Экспорт TXT"), JSON("Экспорт JSON"),
}

internal class VaultDocuments(
    val revision: Int,
    val snackbar: SnackbarHostState,
    val launch: (DocumentAction, String?) -> Unit,
)

/**
 * The default lock policy removes AppShell while DocumentsUI is in front. Keep the
 * launchers registered above that boundary; defer opening the URI until unlock.
 * No document contents or passwords are placed in saved instance state.
 */
@Composable
internal fun rememberVaultDocuments(locked: Boolean): VaultDocuments {
    var action by rememberSaveable { mutableStateOf<DocumentAction?>(null) }
    var serverId by rememberSaveable { mutableStateOf<String?>(null) }
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val complete: (Uri?) -> Unit = {
        uri = it
        if (it == null) {
            action = null
            serverId = null
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), complete)
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), complete)
    val txt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain"), complete)
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), complete)
    val selected = uri
    val current = action
    if (!locked && selected != null && current != null) {
        DocumentDialog(current, selected, serverId) { message ->
            complete(null)
            if (message != null) {
                revision++
                scope.launch { snackbar.showSnackbar(message) }
            }
        }
    }
    return VaultDocuments(revision, snackbar) { request, id ->
        action = request
        serverId = id
        try {
            when (request) {
                DocumentAction.BACKUP -> backup.launch("servers.vpnbk")
                DocumentAction.RESTORE -> open.launch(arrayOf("*/*"))
                DocumentAction.IMPORT -> open.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                DocumentAction.TXT -> txt.launch("profiles.txt")
                DocumentAction.JSON -> json.launch("profiles.json")
            }
        } catch (_: RuntimeException) {
            complete(null)
            scope.launch { snackbar.showSnackbar("Не удалось открыть выбор файла.") }
        }
    }
}

@Composable
private fun DocumentDialog(action: DocumentAction, uri: Uri, serverId: String?, finish: (String?) -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as VpnAutoInstallApp).container
    val create = action == DocumentAction.BACKUP
    val needsPassword = create || action == DocumentAction.RESTORE
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(!needsPassword) }
    LaunchedEffect(running) {
        if (running) {
            val secret = SecretString(password)
            password = ""
            repeat = ""
            val message = try {
                withContext(Dispatchers.IO) {
                    processDocument(container, context.contentResolver, uri, action, serverId, secret)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                e.message
            } catch (_: Exception) {
                if (action == DocumentAction.IMPORT) "Проверьте файл servers.json или JSON экспорта и доступ к хранилищу."
                else "Не удалось обработать файл. Проверьте доступ к файлу и хранилищу."
            }
            finish(message)
        }
    }
    AlertDialog(
        onDismissRequest = { if (!running) finish(null) },
        title = { Text(action.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (running) CircularProgressIndicator()
                else {
                    Detail(if (create) "Шифруются серверы, их данные SSH и профили. Без фразы восстановить их нельзя."
                    else "Записи из бэкапа будут добавлены без замены существующих.")
                    SecretField("Парольная фраза", password) { password = it }
                    if (create) SecretField("Повторите фразу", repeat) { repeat = it }
                }
            }
        },
        confirmButton = {
            if (!running) Button(
                onClick = { running = true }, enabled = password.isNotBlank() && (!create || password == repeat),
            ) { Text(if (create) "Зашифровать" else "Восстановить") }
        },
        dismissButton = {
            if (!running) TextButton(onClick = { finish(null) }) { Text("Отмена") }
        },
    )
}

private const val MAX_DOCUMENT_BYTES = 16 * 1024 * 1024

private suspend fun processDocument(
    container: AppContainer,
    resolver: ContentResolver,
    uri: Uri,
    action: DocumentAction,
    serverId: String?,
    passphrase: SecretString,
): String {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    if (action == DocumentAction.IMPORT || action == DocumentAction.RESTORE) {
        val bytes = checkNotNull(resolver.openInputStream(uri)).use { input ->
            val output = ByteArrayOutputStream()
            val block = ByteArray(8192)
            while (true) {
                val n = input.read(block)
                if (n < 0) break
                require(output.size() + n <= MAX_DOCUMENT_BYTES)
                output.write(block, 0, n)
            }
            output.toByteArray()
        }
        val imported = try {
            if (action == DocumentAction.RESTORE) EncryptedBackup.decryptBackup(bytes, passphrase)
            else DesktopInterop.importDesktopJson(bytes.decodeToString(throwOnInvalidSequence = true))
        } finally {
            bytes.fill(0)
        }
        return container.withVault { repository ->
            val snapshot = repository.load()
            val result = DesktopInterop.mergeImportedRecords(snapshot.servers, imported)
            if (result.addedCount > 0) repository.save(snapshot.copy(servers = result.merged))
            "Добавлено серверов: ${result.addedCount}. Пропущено дубликатов: ${result.skippedCount}."
        }
    }

    val bytes = container.withVault { repository ->
        val servers = repository.load().servers
        if (action == DocumentAction.BACKUP) {
            EncryptedBackup.encryptBackup(servers, passphrase)
        } else {
            val server = servers.single { it.id == serverId }
            val settings = checkNotNull(server.settings)
            val remote = checkNotNull(server.result)
            val text = if (action == DocumentAction.TXT) {
                DesktopInterop.exportTxt(server.host, settings, remote.profiles)
            } else {
                DesktopInterop.exportJson(server.host, settings, remote, remote.profiles, Instant.now().toString())
            }
            text.encodeToByteArray()
        }
    }
    try {
        require(bytes.size <= MAX_DOCUMENT_BYTES)
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    } finally {
        bytes.fill(0)
    }
    return if (action == DocumentAction.BACKUP) "Зашифрованный бэкап сохранён." else "Профили экспортированы."
}

@Composable
private fun SecretField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    )
}

@Composable
private fun VaultActions(documents: VaultDocuments, onChanged: () -> Unit) {
    val container = (LocalContext.current.applicationContext as VpnAutoInstallApp).container
    var account by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf(false) }
    Panel {
        Text("Ключи доступа", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { account = true }, modifier = Modifier.fillMaxWidth()) { Text("Ключ API Vultr") }
        OutlinedButton(onClick = { keys = true }, modifier = Modifier.fillMaxWidth()) { Text("SSH-ключи") }
    }
    Panel {
        Text("Зашифрованный бэкап", style = MaterialTheme.typography.titleMedium)
        Detail("Серверы и профили · AES-256-GCM. Аккаунты Vultr и отдельные ключи не включены.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { documents.launch(DocumentAction.BACKUP, null) }, modifier = Modifier.weight(1f)) {
                Text("Создать")
            }
            OutlinedButton(onClick = { documents.launch(DocumentAction.RESTORE, null) }, modifier = Modifier.weight(1f)) {
                Text("Восстановить")
            }
        }
        HorizontalDivider()
        Text("Импорт с ПК", style = MaterialTheme.typography.titleMedium)
        Detail("Выберите servers.json или JSON экспорта. Сохранённые серверы не будут заменены.")
        OutlinedButton(onClick = { documents.launch(DocumentAction.IMPORT, null) }, modifier = Modifier.fillMaxWidth()) {
            Text("Выбрать JSON")
        }
    }
    if (account) AccountKeySheet(container, { account = false }, onChanged)
    if (keys) SshKeysSheet(container) { keys = false }
}

@Composable
private fun AccountKeySheet(container: AppContainer, dismiss: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            accounts = container.withVault { it.load().vultrAccounts.associate { account -> account.id to account.name } }
            selected = accounts.keys.firstOrNull()
            name = accounts[selected].orEmpty()
            busy = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "Не удалось открыть хранилище."
        }
    }
    VultrSheet("Ключ API Vultr", dismiss) {
        if (accounts.isNotEmpty()) {
            Detail("Выберите аккаунт для замены ключа или добавьте новый.")
            accounts.forEach { (id, label) ->
                TextButton(onClick = { selected = id; name = label; key = "" }, enabled = !busy) {
                    Text(if (id == selected) "✓ $label" else label)
                }
            }
            TextButton(onClick = { selected = null; name = ""; key = "" }, enabled = !busy) { Text("+ Новый аккаунт") }
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Название") })
        SecretField("Новый API-ключ", key) { key = it }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            val id = selected
            val label = name.trim()
            val secret = SecretString(key.trim())
            busy = true
            error = null
            scope.launch {
                try {
                    val proxy = container.withVault { it.load().proxy }
                    val info = runInterruptible(Dispatchers.IO) { VultrClient(secret, proxy).account() }
                    container.withVault { repo ->
                        val data = repo.load()
                        val account = VultrAccount(
                            id ?: UUID.randomUUID().toString(), label.ifBlank { info.name.ifBlank { "Vultr" } }, secret,
                        )
                        val updated = if (id == null) data.vultrAccounts + account else {
                            check(data.vultrAccounts.any { it.id == id })
                            data.vultrAccounts.map { if (it.id == id) account else it }
                        }
                        repo.save(data.copy(vultrAccounts = updated))
                    }
                    key = ""
                    onChanged()
                    dismiss()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = "Не удалось сохранить ключ. Проверьте доступ к Vultr и разрешённые IP."
                } finally {
                    busy = false
                }
            }
        }, enabled = !busy && key.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Проверить и сохранить")
        }
    }
}

@Composable
private fun SshKeysSheet(container: AppContainer, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var keys by remember { mutableStateOf<List<SshPublicInfo>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun copy(value: String) {
        notice = try {
            SensitiveClipboard.copy(context, value)
            "Скопировано."
        } catch (_: RuntimeException) {
            "Не удалось скопировать."
        }
    }
    LaunchedEffect(Unit) {
        try {
            keys = container.withVault { repository ->
                repository.load().availableSshKeys().mapNotNull { runCatchingNonCancellation { it.publicInfo() }.getOrNull() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            notice = "Не удалось открыть ключи."
        } finally {
            busy = false
        }
    }
    VultrSheet("SSH-ключи", dismiss) {
        Detail("Добавьте открытый ключ на сервер в authorized_keys. Закрытый ключ останется в хранилище.")
        keys.forEach { key ->
            Panel {
                Text(key.name, style = MaterialTheme.typography.titleMedium)
                Detail(key.fingerprint)
                TextButton(onClick = { copy(key.fingerprint) }) { Text("Скопировать отпечаток") }
                TextButton(onClick = { copy(key.publicKey) }) { Text("Скопировать открытый ключ") }
            }
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Имя нового ключа") })
        Button(onClick = {
            val label = name.trim().ifBlank { "Ed25519 · ${keys.size + 1}" }
            busy = true
            scope.launch {
                try {
                    val created = container.withVault { repository ->
                        val data = repository.load()
                        val pair = Ed25519Keys.generateKeyPair()
                        val entry = try {
                            VaultSshKey(label, Ed25519Keys.openSshPrivateKey(pair.privateKey))
                        } finally {
                            pair.privateKey.fill(0)
                        }
                        val public = entry.publicInfo()
                        repository.save(data.copy(sshKeys = data.sshKeys + entry))
                        public
                    }
                    keys = keys + created
                    notice = "Ключ сохранён."
                    name = ""
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice = "Не удалось создать ключ."
                } finally {
                    busy = false
                }
            }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Создать Ed25519") }
    }
}
