package com.vpnautoinstall.app.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.runtime.Composable
import com.vpnautoinstall.app.ui.DocumentAction
import com.vpnautoinstall.app.ui.VaultDocuments
import com.vpnautoinstall.app.ui.components.EntryRow
import com.vpnautoinstall.app.ui.components.RuleDivider

@Composable
internal fun VaultBackupSection(documents: VaultDocuments) {
    EntryRow(
        Icons.Outlined.Backup, "Зашифрованный бэкап",
        "Создать · Серверы и профили · AES-256-GCM. Аккаунты Vultr и отдельные ключи не включены.",
        onClick = { documents.launch(DocumentAction.BACKUP, null) },
    )
    RuleDivider()
    EntryRow(
        Icons.Outlined.Restore, "Восстановить бэкап", "Выбрать файл .vpnbk",
        onClick = { documents.launch(DocumentAction.RESTORE, null) },
    )
    RuleDivider()
    EntryRow(
        Icons.Outlined.FileUpload, "Импорт с ПК",
        "Выберите servers.json или JSON экспорта. Сохранённые серверы не будут заменены.",
        onClick = { documents.launch(DocumentAction.IMPORT, null) },
    )
}
