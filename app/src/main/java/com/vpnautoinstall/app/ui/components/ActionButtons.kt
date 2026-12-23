package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun PrimaryPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    PillButton(label, onClick, modifier, enabled, icon, colors.primary, colors.onPrimary)
}

@Composable
internal fun TonalPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    PillButton(label, onClick, modifier, enabled, icon, colors.primaryContainer, colors.primary)
}

@Composable
internal fun DangerPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    PillButton(label, onClick, modifier, enabled, Icons.Outlined.DeleteOutline, colors.errorContainer, colors.error)
}

@Composable
private fun PillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    icon: ImageVector?,
    container: Color,
    content: Color,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = KitTokens.ButtonMinHeight),
        enabled = enabled,
        shape = KitTokens.ButtonShape,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun AuroraExtendedFab(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    ExtendedFloatingActionButton(
        text = { Text(label, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        icon = { Icon(Icons.Outlined.Add, null) },
        onClick = onClick,
        modifier = modifier.height(KitTokens.FabHeight),
        shape = KitTokens.FabShape,
        containerColor = containerColor,
        contentColor = contentColor,
    )
}
