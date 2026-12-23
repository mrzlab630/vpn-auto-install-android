package com.vpnautoinstall.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.vpnautoinstall.app.ui.DocumentAction
import com.vpnautoinstall.app.ui.VaultDocuments
import com.vpnautoinstall.app.ui.components.*

@Composable
internal fun VaultBackupSection(documents: VaultDocuments) {
    ObsidianCard {
        SectionHeader("Зашифрованный бэкап")
        Detail("Серверы и профили · AES-256-GCM. Аккаунты Vultr и отдельные ключи не включены.")
        Button(onClick = { documents.launch(DocumentAction.BACKUP, null) }, modifier = Modifier.fillMaxWidth()) {
            Text("Создать")
        }
        OutlinedButton(onClick = { documents.launch(DocumentAction.RESTORE, null) }, modifier = Modifier.fillMaxWidth()) {
            Text("Восстановить")
        }
        HorizontalDivider()
        SectionHeader("Импорт с ПК")
        Detail("Выберите servers.json или JSON экспорта. Сохранённые серверы не будут заменены.")
        OutlinedButton(onClick = { documents.launch(DocumentAction.IMPORT, null) }, modifier = Modifier.fillMaxWidth()) {
            Text("Выбрать JSON")
        }
    }
}
