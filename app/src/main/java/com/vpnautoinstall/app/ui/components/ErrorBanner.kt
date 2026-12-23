package com.vpnautoinstall.app.ui.components

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.vpnautoinstall.app.R

@Composable
internal fun ErrorBanner(message: String, detail: String? = null, onRetry: (() -> Unit)? = null) {
    ObsidianCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, high = true) {
        StatusPill(message, Tone.BAD)
        if (detail != null) Detail(detail)
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}
