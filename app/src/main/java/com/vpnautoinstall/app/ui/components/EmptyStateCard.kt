package com.vpnautoinstall.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun EmptyStateCard(
    icon: ImageVector,
    tint: Color,
    container: Color,
    @StringRes title: Int,
    @StringRes description: Int,
) {
    ObsidianCard {
        Column(
            Modifier.fillMaxWidth().padding(vertical = KitTokens.CompactGap),
            verticalArrangement = Arrangement.spacedBy(KitTokens.CardGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(shape = KitTokens.CardShape, color = container) {
                Icon(icon, null, Modifier.padding(KitTokens.RowGap).size(KitTokens.HeroIconSize), tint)
            }
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(stringResource(description), Modifier.widthIn(max = 340.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center)
        }
    }
}
