package com.vpnautoinstall.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.vpnautoinstall.app.ui.settings.*
import com.vpnautoinstall.core.model.VaultSettings
import kotlinx.coroutines.launch

data class VaultSummary(val servers: Int, val accounts: Int)

@Composable
internal fun VaultSettingsScreen(
    documents: VaultDocuments,
    settings: VaultSettings,
    onSecureScreen: suspend (Boolean) -> Unit,
    onTimeout: suspend (Int) -> Unit,
    loadSummary: suspend () -> VaultSummary,
) {
    var changed by remember { mutableIntStateOf(0) }
    VaultStatus(loadSummary, documents.revision, changed)
    VaultCredentialsSection { changed++ }
    VaultBackupSection(documents)
    VaultPrivacySection(settings, onSecureScreen, onTimeout)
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
