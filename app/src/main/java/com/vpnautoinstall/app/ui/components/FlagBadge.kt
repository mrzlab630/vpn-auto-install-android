package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun FlagBadge(flag: String?, cloud: Boolean = false, size: Dp = 38.dp) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).background(colors.surfaceContainerHigh, CircleShape)
            .border(1.dp, colors.outlineVariant.copy(alpha = 0.6f), CircleShape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (flag.isNullOrBlank()) {
            Icon(if (cloud) Icons.Outlined.Cloud else Icons.Outlined.Public, null,
                Modifier.size(size * 0.55f), colors.onSurfaceVariant)
        } else {
            val emojiSize = with(LocalDensity.current) { (size * 0.58f).toSp() }
            Text(flag, fontSize = emojiSize, lineHeight = emojiSize, maxLines = 1)
        }
    }
}
