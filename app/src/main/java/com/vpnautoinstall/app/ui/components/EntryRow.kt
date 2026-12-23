package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun EntryRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp).padding(vertical = KitTokens.CompactGap),
        horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), colors.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Detail(subtitle)
        }
        if (trailing != null) trailing()
        else Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), colors.onSurfaceVariant)
    }
}

@Composable
internal fun RuleDivider() {
    HorizontalDivider(thickness = 1.dp, color = KitTokens.Rule)
}
