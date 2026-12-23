package com.vpnautoinstall.app.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
        profiles.forEachIndexed { index, name ->
            Text(name)
            ProfileActions(recordId, index, profileUri, onQr)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompactVpnProfileRow(
    recordId: String,
    index: Int,
    protocol: String,
    name: String,
    profileUri: suspend (String, Int) -> String,
    onQr: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
            StatusPill(protocol, Tone.INFO)
            if (name.isNotBlank() && name != protocol) {
                Text(name, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleSmall)
            }
        }
        ProfileActions(recordId, index, profileUri, onQr)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileActions(
    recordId: String,
    index: Int,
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
        ProfileButton(Icons.Outlined.ContentCopy, "Копировать") { export(false) }
        ProfileButton(Icons.Outlined.QrCode, "QR") { onQr(index) }
        ProfileButton(Icons.Outlined.Share, "Поделиться") { export(true) }
    }
    if (copied == true) StatusPill("Ссылка скопирована.", Tone.OK)
    if (copied == false) ErrorBanner("Не удалось передать профиль.")
}

@Composable
private fun ProfileButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = Modifier.sizeIn(minWidth = KitTokens.TouchTarget, minHeight = KitTokens.TouchTarget)) {
        Icon(icon, null, Modifier.size(KitTokens.SmallIconSize))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
