package com.vpnautoinstall.app.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.ui.util.SensitiveClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ProfileActionsCard(
    recordId: String,
    profiles: List<String>,
    profileUri: suspend (String, Int) -> String,
    onQr: (Int) -> Unit,
    label: String? = null,
) {
    ObsidianCard {
        SectionHeader("Профили (${profiles.size})")
        if (label != null) Detail(label)
        if (profiles.isEmpty()) Detail("Нет сохранённых профилей.")
        else Detail("Ссылки и QR-коды дают доступ к VPN. Передавайте их только доверенным людям.")
        Column {
            profiles.forEachIndexed { index, name ->
                if (index > 0) RuleDivider()
                CompactVpnProfileRow(recordId, index, null, name, profileUri, onQr)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompactVpnProfileRow(
    recordId: String,
    index: Int,
    protocol: String?,
    name: String,
    profileUri: suspend (String, Int) -> String,
    onQr: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember(recordId, index) { mutableStateOf<Boolean?>(null) }
    fun export(share: Boolean) {
        scope.launch {
            copied = try {
                val uri = profileUri(recordId, index)
                if (share) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, uri)
                    context.startActivity(Intent.createChooser(send, "Поделиться профилем"))
                    null
                } else {
                    SensitiveClipboard.copy(context, uri)
                    true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.align(Alignment.CenterVertically).padding(vertical = 4.dp)) {
            Text(name.ifBlank { protocol.orEmpty() }, style = MaterialTheme.typography.titleSmall)
            if (protocol != null && name.isNotBlank() && name != protocol) {
                Text(protocol, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.align(Alignment.CenterVertically)) {
            ProfileButton(Icons.Outlined.ContentCopy, "Коп.", "Копировать") { export(false) }
            ProfileButton(Icons.Outlined.QrCode, "QR", "Показать QR-код") { onQr(index) }
            ProfileButton(Icons.Outlined.Share, "Подел.", "Поделиться") { export(true) }
        }
    }
    if (copied == true) StatusPill("Ссылка скопирована.", Tone.OK)
    if (copied == false) ErrorBanner("Не удалось передать профиль.")
}

@Composable
private fun ProfileButton(icon: ImageVector, label: String, description: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = Modifier.sizeIn(minWidth = KitTokens.TouchTarget, minHeight = KitTokens.TouchTarget)) {
        Icon(icon, null, Modifier.size(17.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, Modifier.clearAndSetSemantics { contentDescription = description },
            style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
