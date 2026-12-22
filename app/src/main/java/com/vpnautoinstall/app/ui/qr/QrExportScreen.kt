package com.vpnautoinstall.app.ui.qr

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.DocumentAction
import com.vpnautoinstall.app.ui.VaultDocuments
import com.vpnautoinstall.app.ui.theme.Aurora
import com.vpnautoinstall.app.ui.util.SensitiveClipboard
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.profile.DesktopInterop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ClientLink(val name: String, val uri: SecretString)

@Composable
internal fun QrExportScreen(
    serverId: String,
    documents: VaultDocuments,
    onBack: () -> Unit,
    onLock: () -> Unit,
    initialIndex: Int = 0,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as VpnAutoInstallApp).container
    val window = (context as? Activity)?.window
    var boost by remember { mutableStateOf(false) }
    var profiles by remember(serverId) { mutableStateOf<List<ClientLink>?>(null) }
    var index by remember(serverId) { mutableIntStateOf(0) }
    var notice by remember(index) { mutableStateOf<String?>(null) }
    var export by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    LaunchedEffect(serverId, initialIndex) {
        val links = try {
            container.withVault { repository ->
                val server = repository.load().servers.single { it.id == serverId }
                server.result?.profiles.orEmpty().map { ClientLink(it.name, SecretString(DesktopInterop.clientUri(it))) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        index = initialIndex.takeIf { it in links.indices } ?: 0
        profiles = links
    }
    DisposableEffect(window, boost) {
        val previous = window?.attributes?.screenBrightness
        if (window != null && boost) window.attributes = window.attributes.apply { screenBrightness = 1f }
        onDispose {
            if (window != null && boost && previous != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }

    fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: RuntimeException) {
            notice = "Не найдено приложение для открытия профиля."
        }
    }

    Column(
        Modifier.widthIn(max = 540.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Назад") }
            Text("Профили VPN", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = onLock) { Icon(Icons.Outlined.Lock, "Заблокировать") }
        }
        val items = profiles
        if (items == null) CircularProgressIndicator()
        else if (items.isEmpty()) Text("Нет доступных профилей для экспорта.", color = MaterialTheme.colorScheme.error)
        else {
            val current = items[index]
            Surface(shape = MaterialTheme.shapes.large, color = Aurora.WarningContainer) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.WarningAmber, null, tint = Aurora.Warning)
                    Text("QR-код и ссылка дают доступ к VPN. Передавайте их только доверенным людям.",
                        color = Aurora.Warning, style = MaterialTheme.typography.bodySmall)
                }
            }
            key(index) { QrCard(current.uri) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { index-- }, enabled = index > 0) {
                    Icon(Icons.Outlined.ChevronLeft, "Предыдущий профиль")
                }
                Text("${current.name} · ${index + 1} из ${items.size}", Modifier.weight(1f),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { index++ }, enabled = index < items.lastIndex) {
                    Icon(Icons.Outlined.ChevronRight, "Следующий профиль")
                }
            }
            FilterChip(selected = boost, onClick = { boost = !boost }, enabled = window != null,
                label = { Text("Усилить яркость") }, leadingIcon = { Icon(Icons.Outlined.BrightnessHigh, null) })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    notice = try {
                        SensitiveClipboard.copy(context, current.uri.reveal())
                        "Ссылка скопирована."
                    } catch (_: RuntimeException) {
                        "Не удалось скопировать ссылку."
                    }
                }, modifier = Modifier.weight(1f)) { Text("Копировать") }
                OutlinedButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, current.uri.reveal())
                    launch(Intent.createChooser(send, "Поделиться профилем"))
                }, modifier = Modifier.weight(1f)) { Text("Поделиться") }
            }
            OutlinedButton(onClick = {
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(current.uri.reveal())))
            }, modifier = Modifier.fillMaxWidth()) { Text("Открыть в VPN-клиенте") }
            TextButton(onClick = { export = true }) { Text("Экспорт TXT/JSON") }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
    if (export) {
        AlertDialog(
            onDismissRequest = { export = false },
            title = { Text("Экспорт всех профилей") },
            text = { Text("Файл содержит открытые ссылки доступа без шифрования.", color = Aurora.Warning) },
            confirmButton = {
                TextButton(onClick = { export = false; documents.launch(DocumentAction.TXT, serverId) }) { Text("TXT") }
                TextButton(onClick = { export = false; documents.launch(DocumentAction.JSON, serverId) }) { Text("JSON") }
            },
            dismissButton = { TextButton(onClick = { export = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun QrCard(uri: SecretString) {
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        try {
            image = withContext(Dispatchers.Default) { qrCodeBitmap(uri.reveal()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    Surface(shape = MaterialTheme.shapes.large, color = Color.White) {
        BoxWithConstraints(
            Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(1f).padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = image
            if (bitmap != null) {
                val size = with(LocalDensity.current) {
                    val scale = (maxWidth.roundToPx() / bitmap.width).coerceAtLeast(1)
                    (bitmap.width * scale).toDp()
                }
                Image(bitmap, "QR-код профиля", Modifier.size(size), filterQuality = FilterQuality.None)
            } else if (failed) Text("Не удалось создать QR-код", color = Color.Black)
            else CircularProgressIndicator()
        }
    }
}
