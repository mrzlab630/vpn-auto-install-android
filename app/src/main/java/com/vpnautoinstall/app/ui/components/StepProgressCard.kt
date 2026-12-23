package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.vpnautoinstall.app.ui.theme.Aurora

@Composable
internal fun StepProgressCard(
    steps: List<String>,
    current: Int,
    title: String,
    done: Boolean = false,
    cancelled: Boolean = false,
    failed: Boolean = false,
    skipped: Set<Int> = emptySet(),
) {
    val colors = MaterialTheme.colorScheme
    val accent = when {
        cancelled -> colors.onSurfaceVariant
        failed -> colors.error
        done -> Aurora.Success
        else -> colors.primary
    }
    ObsidianCard(high = true) {
        SectionHeader(title) {
            Text("$current/${steps.size}", color = accent, style = MaterialTheme.typography.labelLarge)
        }
        LinearProgressIndicator(progress = { current.toFloat() / steps.size },
            modifier = Modifier.fillMaxWidth(), color = accent)
        steps.forEachIndexed { index, name ->
            val number = index + 1
            val skip = number in skipped
            val complete = !skip && !cancelled && (done || number < current)
            val color = when {
                skip || cancelled -> colors.onSurfaceVariant
                complete -> Aurora.Success
                number == current -> accent
                else -> colors.onSurfaceVariant
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap)) {
                if (complete) {
                    Icon(Icons.Outlined.CheckCircle, "Выполнено", Modifier.size(KitTokens.SmallIconSize), tint = color)
                } else {
                    Text(if (skip) "—" else number.toString(), Modifier.width(KitTokens.SmallIconSize), color = color)
                }
                Text(name + if (skip) " · не требуется" else "", color = color, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
