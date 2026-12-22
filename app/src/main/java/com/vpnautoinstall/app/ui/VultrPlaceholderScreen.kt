package com.vpnautoinstall.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.vpnautoinstall.app.R

@Composable
fun VultrPlaceholderScreen() {
    EmptyState(
        Icons.Outlined.CloudQueue,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.secondaryContainer,
        R.string.vultr_empty,
        R.string.vultr_hint,
    )
}
