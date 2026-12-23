package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ObsidianCard(
    modifier: Modifier = Modifier,
    high: Boolean = false,
    onClick: (() -> Unit)? = null,
    color: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tone = color ?: if (high) colors.surfaceContainerHigh else colors.surfaceContainerLow
    val body: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(KitTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(KitTokens.CardGap),
            content = content,
        )
    }
    if (onClick == null) {
        Surface(modifier, shape = KitTokens.CardShape, color = tone, border = null, content = body)
    } else {
        Surface(onClick = onClick, modifier = modifier, shape = KitTokens.CardShape,
            color = tone, border = null, content = body)
    }
}

@Composable
internal fun HostCard(
    name: String,
    address: String,
    flag: String?,
    cloud: Boolean,
    description: String,
    onClick: () -> Unit,
    metadata: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = KitTokens.CardShape, color = colors.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = KitTokens.CardPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap)) {
                FlagBadge(flag, cloud)
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(address, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Outlined.ChevronRight, description, Modifier.size(20.dp), colors.onSurfaceVariant)
            }
            metadata()
        }
    }
}

@Composable
internal fun Detail(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
