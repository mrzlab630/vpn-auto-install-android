package com.vpnautoinstall.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.vpnautoinstall.app.AppContainer
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.vultr.VultrAccountSheet
import com.vpnautoinstall.app.ui.vultr.VultrViewModel
import com.vpnautoinstall.core.crypto.Ed25519Keys
import com.vpnautoinstall.core.ssh.SshPublicInfo
import com.vpnautoinstall.core.ssh.publicInfo
import com.vpnautoinstall.core.util.runCatchingNonCancellation
import com.vpnautoinstall.core.vault.VaultSshKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun VaultCredentialsSection(vm: VultrViewModel, onChanged: () -> Unit) {
    val container = (LocalContext.current.applicationContext as VpnAutoInstallApp).container
    var account by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf(false) }
    EntryRow(Icons.Outlined.Key, "Ключ API Vultr", "Подключение аккаунта Vultr", onClick = { account = true })
    RuleDivider()
    EntryRow(Icons.Outlined.Terminal, "SSH-ключи", "Открытые ключи и отпечатки", onClick = { keys = true })
    if (account) VultrAccountSheet(existing = true, dismiss = { account = false }, save = vm::saveAccount) {
        onChanged()
    }
    if (keys) SshKeysSheet(container) { keys = false }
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
        PrimaryPillButton("Создать Ed25519", onClick = {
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
        }, enabled = !busy && !loadFailed, modifier = Modifier.fillMaxWidth())
    }
}
