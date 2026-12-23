package com.vpnautoinstall.app.ui.qr

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.DocumentAction
import com.vpnautoinstall.app.ui.VaultDocuments
import com.vpnautoinstall.app.ui.components.*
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
    var copied by remember(index) { mutableStateOf(false) }
    var error by remember(index) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var loadFailed by remember(serverId) { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    LaunchedEffect(serverId, initialIndex, attempt) {
        loadFailed = false
        profiles = null
        val links = try {
            container.withVault { repository ->
                val server = repository.load().servers.single { it.id == serverId }
                server.result?.profiles.orEmpty().map { ClientLink(it.name, SecretString(DesktopInterop.clientUri(it))) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
            null
        }
        if (links != null) {
            index = initialIndex.takeIf { it in links.indices } ?: 0
            profiles = links
        }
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
        copied = false
        error = null
        try {
            context.startActivity(intent)
        } catch (_: RuntimeException) {
            error = "Не найдено приложение для открытия профиля."
        }
    }

    Column(
        Modifier.screenWidth().fillMaxHeight().verticalScroll(rememberScrollState()).padding(KitTokens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(KitTokens.ListGap),
    ) {
        ScreenHeader("QR и экспорт", onLock, onBack)
        val items = profiles
        if (loadFailed) ErrorBanner(stringResource(R.string.vault_error)) { attempt++ }
        else if (items == null) CircularProgressIndicator()
        else if (items.isEmpty()) ErrorBanner("Нет доступных профилей для экспорта.")
        else {
            val current = items[index]
            StatusPill("QR-код и ссылка дают доступ к VPN. Передавайте их только доверенным людям.", Tone.WARN)
            key(index) { QrCard(current.uri, boost) }
            val colors = MaterialTheme.colorScheme
            val pagerButton = Modifier.size(KitTokens.IconButtonSize).background(colors.surfaceContainerHigh, CircleShape)
            val pagerColors = IconButtonDefaults.iconButtonColors(contentColor = colors.primary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                IconButton(onClick = { index-- }, enabled = index > 0, modifier = pagerButton, colors = pagerColors) {
                    Icon(Icons.Outlined.ChevronLeft, "Предыдущий профиль")
                }
                Text("${current.name} · ${index + 1} из ${items.size}", Modifier.weight(1f, fill = false),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, fontSize = 17.sp)
                IconButton(onClick = { index++ }, enabled = index < items.lastIndex, modifier = pagerButton, colors = pagerColors) {
                    Icon(Icons.Outlined.ChevronRight, "Следующий профиль")
                }
            }
            val chip = if (boost) Modifier.background(colors.primaryContainer)
                else Modifier.border(KitTokens.Border, KitTokens.ButtonShape)
            val tint = when {
                window == null -> colors.onSurfaceVariant
                boost -> colors.primary
                else -> colors.onSurface
            }
            Row(
                Modifier.height(44.dp).clip(KitTokens.ButtonShape).then(chip)
                    .toggleable(boost, enabled = window != null, role = Role.Switch) { boost = it }
                    .padding(horizontal = KitTokens.CardPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap),
            ) {
                Icon(Icons.Outlined.WbSunny, null, Modifier.size(18.dp), tint)
                Text(if (boost) "Яркость усилена" else "Усилить яркость", color = tint,
                    style = MaterialTheme.typography.labelLarge)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KitTokens.CardGap)) {
                TonalPillButton("Копировать", onClick = {
                    error = null
                    copied = try {
                        SensitiveClipboard.copy(context, current.uri.reveal())
                        true
                    } catch (_: RuntimeException) {
                        error = "Не удалось скопировать ссылку."
                        false
                    }
                }, modifier = Modifier.weight(1f), icon = Icons.Outlined.ContentCopy)
                TonalPillButton("Поделиться", onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, current.uri.reveal())
                    launch(Intent.createChooser(send, "Поделиться профилем"))
                }, modifier = Modifier.weight(1f), icon = Icons.Outlined.Share)
            }
            if (copied) StatusPill("Ссылка скопирована.", Tone.OK)
            PrimaryPillButton("Открыть в VPN-клиенте", onClick = {
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(current.uri.reveal())))
            }, modifier = Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Outlined.OpenInNew)
            TextButton(onClick = { export = true }) { Text("Экспорт TXT/JSON") }
            error?.let { ErrorBanner(it) }
        }
    }
    if (export) {
        ConfirmActionDialog(
            title = "Экспорт всех профилей",
            confirmLabel = "JSON",
            onDismiss = { export = false },
            onConfirm = { export = false; documents.launch(DocumentAction.JSON, serverId) },
            alternativeAction = {
                TextButton(onClick = { export = false; documents.launch(DocumentAction.TXT, serverId) }) { Text("TXT") }
            },
        ) {
            StatusPill("Файл содержит открытые ссылки доступа без шифрования.", Tone.WARN)
        }
    }
}

@Composable
private fun QrCard(uri: SecretString, boost: Boolean) {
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
    val radius = 14.dp
    BoxWithConstraints(
        Modifier.widthIn(max = 328.dp).fillMaxWidth().aspectRatio(1f)
            .drawBehind {
                if (boost) {
                    for (step in 1..4) {
                        val spread = (step * 3).dp.toPx()
                        drawRoundRect(
                            Color.White.copy(alpha = 0.06f),
                            topLeft = Offset(-spread, -spread),
                            size = Size(size.width + spread * 2, size.height + spread * 2),
                            cornerRadius = CornerRadius(radius.toPx() + spread),
                        )
                    }
                }
            }
            .background(Color.White, RoundedCornerShape(radius)).padding(KitTokens.CompactGap),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        if (bitmap != null) {
            val size = with(LocalDensity.current) {
                val scale = (maxWidth.roundToPx() / bitmap.width).coerceAtLeast(1)
                (bitmap.width * scale).toDp()
            }
            Image(bitmap, "QR-код профиля", Modifier.size(size), filterQuality = FilterQuality.None)
        } else if (failed) ErrorBanner("Не удалось создать QR-код")
        else CircularProgressIndicator()
    }
}
