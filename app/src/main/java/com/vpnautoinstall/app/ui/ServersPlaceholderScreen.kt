package com.vpnautoinstall.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.vpnautoinstall.app.R

@Composable
fun ServersPlaceholderScreen() {
    EmptyState(
        Icons.Outlined.Dns,
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.primaryContainer,
        R.string.no_servers,
        R.string.servers_hint,
    )
}
