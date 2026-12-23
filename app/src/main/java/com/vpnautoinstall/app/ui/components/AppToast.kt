package com.vpnautoinstall.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.config.AppConfig.Ui
import kotlinx.coroutines.delay

internal enum class ToastTone { INFO, OK, ERROR }

internal data class ToastMessage(val id: Long, val text: String, val tone: ToastTone = ToastTone.INFO)

internal class AppToastState {
    private var nextId = 0L
    internal var sheetHosts by mutableIntStateOf(0)
    var current by mutableStateOf<ToastMessage?>(null)
        private set

    fun show(text: String, tone: ToastTone = ToastTone.INFO) {
        current = ToastMessage(++nextId, text.trimEnd('.'), tone)
    }

    fun dismiss() {
        current = null
    }

    fun dismiss(id: Long) {
        if (current?.id == id) dismiss()
    }
}

internal val LocalAppToast = compositionLocalOf { AppToastState() }

@Composable
internal fun AppToastOverlay(state: AppToastState, modifier: Modifier = Modifier, isSheetHost: Boolean = false) {
    val message = state.current
    // The shell keeps the same timer when a dialog window takes over rendering.
    if (!isSheetHost) {
        LaunchedEffect(message?.id) {
            if (message != null) {
                delay(Ui.TOAST_DURATION_MS)
                state.dismiss(message.id)
            }
        }
    }
    if (isSheetHost || state.sheetHosts == 0) {
        Box(modifier, contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(
                visible = message != null,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
            ) {
                // Retain the text only until the exit animation disposes this content.
                var last by remember { mutableStateOf(message) }
                if (message != null) SideEffect { last = message }
                (message ?: last)?.let { ToastPill(it) }
            }
        }
    }
}

@Composable
private fun ToastPill(message: ToastMessage) {
    val colors = MaterialTheme.colorScheme
    val (icon, accent) = when (message.tone) {
        ToastTone.OK -> Icons.Outlined.CheckCircle to Color(0xFF62E3AE)
        ToastTone.ERROR -> Icons.Outlined.ErrorOutline to Color(0xFFFF918E)
        ToastTone.INFO -> Icons.Outlined.Info to Color(0xFF73D5FF)
    }
    Surface(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(28.dp),
        color = colors.surfaceContainerHigh,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = accent)
            Text(message.text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
