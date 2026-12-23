package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnautoinstall.app.ui.theme.Aurora

internal enum class Tone { OK, WARN, BAD, INFO, CLOUD, NEUTRAL }

@Composable
internal fun StatusPill(
    label: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    val colors = MaterialTheme.colorScheme
    val (icon, tint, background) = when (tone) {
        Tone.OK -> Triple(Icons.Outlined.CheckCircle, Aurora.Success, Aurora.SuccessContainer)
        Tone.WARN -> Triple(Icons.Outlined.WarningAmber, Aurora.Warning, Aurora.WarningContainer)
        Tone.BAD -> Triple(Icons.Outlined.ErrorOutline, colors.error, colors.errorContainer)
        Tone.INFO -> Triple(Icons.Outlined.Info, colors.primary, colors.primaryContainer)
        Tone.CLOUD -> Triple(Icons.Outlined.CloudQueue, colors.secondary, colors.secondaryContainer)
        Tone.NEUTRAL -> Triple(Icons.Outlined.Info, colors.onSurfaceVariant, colors.surfaceContainerHighest)
    }
    Surface(modifier, color = background, contentColor = tint, shape = KitTokens.PillShape) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, null, Modifier.size(15.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontSize = 13.sp,
                lineHeight = 18.sp, fontWeight = FontWeight.Medium,
                maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
    }
}
