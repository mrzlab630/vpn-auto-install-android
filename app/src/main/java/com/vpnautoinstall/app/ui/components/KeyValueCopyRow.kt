package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.vpnautoinstall.app.ui.util.SensitiveClipboard

@Composable
internal fun KeyValueCopyRow(label: String, value: String) {
    val context = LocalContext.current
    var copied by remember(value) { mutableStateOf<Boolean?>(null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Detail(label)
            Text(value.ifBlank { "—" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
            if (copied == true) Detail("Скопировано.")
        }
        if (value.isNotBlank()) {
            IconButton(onClick = {
                copied = try {
                    SensitiveClipboard.copy(context, value)
                    true
                } catch (_: RuntimeException) {
                    false
                }
            }) {
                Icon(Icons.Outlined.ContentCopy, "Скопировать $label", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (copied == false) ErrorBanner("Не удалось скопировать.")
}
