package com.vpnautoinstall.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import com.vpnautoinstall.app.ui.components.AppToastState
import com.vpnautoinstall.app.ui.components.ObsidianCard
import com.vpnautoinstall.app.ui.components.RuleDivider
import com.vpnautoinstall.app.ui.components.SectionHeader
import com.vpnautoinstall.app.ui.components.ToastTone
import com.vpnautoinstall.app.ui.settings.*
import com.vpnautoinstall.app.ui.vultr.VultrViewModel
import com.vpnautoinstall.core.model.CloudMeta
import com.vpnautoinstall.core.model.VaultSettings

data class VaultSummary(val servers: Int, val accounts: Int)

@Composable
internal fun VaultSettingsScreen(
    documents: VaultDocuments,
    settings: VaultSettings,
    onSecureScreen: suspend (Boolean) -> Unit,
    onTimeout: suspend (Int) -> Unit,
    loadSummary: suspend () -> VaultSummary,
    vultrVm: VultrViewModel,
    onVaultChanged: () -> Unit,
) {
    var changed by remember { mutableIntStateOf(0) }
    VaultStatus(loadSummary, documents.revision, changed)
    VaultPrivacySection(settings, onSecureScreen, onTimeout)
    SectionHeader("Ключи и данные")
    ObsidianCard {
        Column {
            VaultCredentialsSection(vultrVm) { changed++; onVaultChanged() }
            RuleDivider()
            VaultBackupSection(documents)
        }
    }
}

internal enum class DocumentAction(val title: String) {
    BACKUP("Создать бэкап"), RESTORE("Восстановить бэкап"), IMPORT("Импорт с ПК"),
    TXT("Экспорт TXT"), JSON("Экспорт JSON"),
}

internal data class ImportLink(val cloud: CloudMeta, val mainIp: String, val ipv6: String)

private val linkSaver = listSaver<ImportLink?, String>(
    save = { link ->
        if (link == null) emptyList() else with(link.cloud) {
            listOf(provider, instanceId, region, plan, accountId.orEmpty(), link.mainIp, link.ipv6)
        }
    },
    restore = { ImportLink(CloudMeta(it[0], it[1], it[2], it[3], it[4]), it[5], it[6]) },
)

internal class VaultDocuments(
    val revision: Int,
    val toast: AppToastState,
    val launchImportFor: (ImportLink) -> Unit,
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
    var link by rememberSaveable(stateSaver = linkSaver) { mutableStateOf<ImportLink?>(null) }
    var serverId by rememberSaveable { mutableStateOf<String?>(null) }
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val toast = remember { AppToastState() }
    LaunchedEffect(locked) { if (locked) toast.dismiss() }
    val complete: (Uri?) -> Unit = {
        uri = it
        if (it == null) {
            action = null
            serverId = null
            link = null
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), complete)
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), complete)
    val txt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain"), complete)
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), complete)
    val selected = uri
    val current = action
    if (!locked && selected != null && current != null) {
        DocumentDialog(current, selected, serverId, link) { message ->
            complete(null)
            if (message != null) {
                revision++
                toast.show(message, ToastTone.OK)
            }
        }
    }
    fun launch(request: DocumentAction, id: String?, target: ImportLink? = null) {
        link = target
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
            toast.show("Не удалось открыть выбор файла", ToastTone.ERROR)
        }
    }
    return VaultDocuments(revision, toast, { launch(DocumentAction.IMPORT, null, it) }) { request, id ->
        launch(request, id)
    }
}
