package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal fun ObsidianCard(
    modifier: Modifier = Modifier,
    high: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tone = if (high) colors.surfaceContainerHigh else colors.surfaceContainerLow
    val body: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(KitTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
            content = content,
        )
    }
    if (onClick == null) {
        Surface(modifier, shape = KitTokens.CardShape, color = tone, border = KitTokens.Border, content = body)
    } else {
        Surface(onClick = onClick, modifier = modifier, shape = KitTokens.CardShape,
            color = tone, border = KitTokens.Border, content = body)
    }
}

@Composable
internal fun Detail(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
