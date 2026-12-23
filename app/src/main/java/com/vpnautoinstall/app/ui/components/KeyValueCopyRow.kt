package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.vpnautoinstall.app.ui.util.SensitiveClipboard

@Composable
internal fun KeyValueCopyRow(label: String, value: String) {
    val context = LocalContext.current
    val toast = LocalAppToast.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Detail(label)
            Text(value.ifBlank { "—" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
        }
        if (value.isNotBlank()) {
            IconButton(onClick = {
                try {
                    SensitiveClipboard.copy(context, value)
                    toast.show("Скопировано: $label", ToastTone.OK)
                } catch (_: RuntimeException) {
                    toast.show("Не удалось скопировать", ToastTone.ERROR)
                }
            }) {
                Icon(Icons.Outlined.ContentCopy, "Скопировать $label", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
