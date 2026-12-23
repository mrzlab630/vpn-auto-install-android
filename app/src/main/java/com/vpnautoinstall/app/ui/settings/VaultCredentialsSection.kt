package com.vpnautoinstall.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.vpnautoinstall.app.AppContainer
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.core.cloud.VultrClient
import com.vpnautoinstall.core.crypto.Ed25519Keys
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.VultrAccount
import com.vpnautoinstall.core.ssh.SshPublicInfo
import com.vpnautoinstall.core.ssh.publicInfo
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import com.vpnautoinstall.core.vault.VaultSshKey
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

@Composable
internal fun VaultCredentialsSection(onChanged: () -> Unit) {
    val container = (LocalContext.current.applicationContext as VpnAutoInstallApp).container
    var account by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf(false) }
    ObsidianCard {
        SectionHeader("Ключи доступа")
        OutlinedButton(onClick = { account = true }, modifier = Modifier.fillMaxWidth()) { Text("Ключ API Vultr") }
        OutlinedButton(onClick = { keys = true }, modifier = Modifier.fillMaxWidth()) { Text("SSH-ключи") }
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
    var attempt by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        loadFailed = false
        busy = true
        try {
            accounts = container.withVault { it.load().vultrAccounts.associate { account -> account.id to account.name } }
            selected = accounts.keys.firstOrNull()
            name = accounts[selected].orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            busy = false
        }
    }
    FormSheet("Ключ API Vultr", dismiss) {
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
        if (loadFailed) ErrorBanner(stringResource(R.string.vault_error)) { attempt++ }
        error?.let { ErrorBanner(it) }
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
        }, enabled = !busy && !loadFailed && key.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Проверить и сохранить")
        }
    }
}

@Composable
private fun SshKeysSheet(container: AppContainer, dismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var keys by remember { mutableStateOf<List<SshPublicInfo>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        loadFailed = false
        busy = true
        try {
            keys = container.withVault { repository ->
                repository.load().availableSshKeys().mapNotNull { runCatchingNonCancellation { it.publicInfo() }.getOrNull() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            busy = false
        }
    }
    FormSheet("SSH-ключи", dismiss) {
        Detail("Добавьте открытый ключ на сервер в authorized_keys. Закрытый ключ останется в хранилище.")
        keys.forEach { key ->
            ObsidianCard {
                SectionHeader(key.name)
                KeyValueCopyRow("Отпечаток", key.fingerprint)
                KeyValueCopyRow("Открытый ключ", key.publicKey)
            }
        }
        if (loadFailed) ErrorBanner(stringResource(R.string.vault_error)) { attempt++ }
        error?.let { ErrorBanner(it) }
        notice?.let { StatusPill(it, Tone.OK) }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Имя нового ключа") })
        Button(onClick = {
            val label = name.trim().ifBlank { "Ed25519 · ${keys.size + 1}" }
            busy = true
            notice = null
            error = null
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
                    error = "Не удалось создать ключ."
                } finally {
                    busy = false
                }
            }
        }, enabled = !busy && !loadFailed, modifier = Modifier.fillMaxWidth()) { Text("Создать Ed25519") }
    }
}
