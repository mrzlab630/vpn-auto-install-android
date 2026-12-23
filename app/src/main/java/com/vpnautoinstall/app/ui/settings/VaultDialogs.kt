package com.vpnautoinstall.app.ui.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.vpnautoinstall.app.AppContainer
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.DocumentAction
import com.vpnautoinstall.app.ui.ImportLink
import com.vpnautoinstall.app.ui.diagnostics.ServerLibrary
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.profile.BackupException
import com.vpnautoinstall.core.profile.DesktopInterop
import com.vpnautoinstall.core.profile.EncryptedBackup
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DocumentDialog(action: DocumentAction, uri: Uri, serverId: String?, link: ImportLink?, finish: (String?) -> Unit) {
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
                    processDocument(container, context.contentResolver, uri, action, serverId, link, secret)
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
    ConfirmActionDialog(
        title = action.title,
        confirmLabel = if (create) "Зашифровать" else "Восстановить",
        onDismiss = { finish(null) },
        onConfirm = { running = true },
        enabled = password.isNotBlank() && (!create || password == repeat),
        running = running,
    ) {
        Detail(if (create) "Шифруются серверы, их данные SSH и профили. Без фразы восстановить их нельзя."
            else "Записи из бэкапа будут добавлены без замены существующих.")
        SecretField("Парольная фраза", password) { password = it }
        if (create) SecretField("Повторите фразу", repeat) { repeat = it }
    }
}

private const val MAX_DOCUMENT_BYTES = 16 * 1024 * 1024

private suspend fun processDocument(
    container: AppContainer,
    resolver: ContentResolver,
    uri: Uri,
    action: DocumentAction,
    serverId: String?,
    link: ImportLink?,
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
            var linked = 0
            val records = if (action == DocumentAction.IMPORT && link != null) {
                result.merged.map { record ->
                    if (record.cloud == null && ServerLibrary.matchesAddress(record.host, link.mainIp, link.ipv6)) {
                        linked++
                        record.copy(cloud = link.cloud)
                    } else record
                }
            } else result.merged
            if (result.addedCount > 0 || linked > 0) repository.save(snapshot.copy(servers = records))
            "Добавлено серверов: ${result.addedCount}. Пропущено дубликатов: ${result.skippedCount}." +
                if (link != null) " Связано с Vultr: $linked." else ""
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
internal fun SecretField(label: String, value: String, enabled: Boolean = true, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    )
}
