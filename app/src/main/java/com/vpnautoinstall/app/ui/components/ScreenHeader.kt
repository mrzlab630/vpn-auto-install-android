package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnautoinstall.app.R

@Composable
internal fun ScreenHeader(
    title: String,
    onLock: () -> Unit,
    onBack: (() -> Unit)? = null,
    cloud: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(KitTokens.IconButtonSize)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Назад",
                    tint = if (cloud) colors.secondary else colors.primary)
            }
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
            fontSize = if (onBack == null) 28.sp else 24.sp, lineHeight = if (onBack == null) 34.sp else 29.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        actions()
        IconButton(onClick = onLock, modifier = Modifier.size(KitTokens.IconButtonSize)) {
            Icon(Icons.Outlined.Lock, stringResource(R.string.lock_now), tint = colors.onSurfaceVariant)
        }
    }
}
