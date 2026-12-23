package com.vpnautoinstall.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.VaultSummary
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.core.model.VaultSettings
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun VaultPrivacySection(
    settings: VaultSettings,
    onSecureScreen: suspend (Boolean) -> Unit,
    onTimeout: suspend (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var showTimeout by remember { mutableStateOf(false) }
    var writeFailed by remember { mutableStateOf(false) }

    fun persist(change: suspend () -> Unit) {
        scope.launch {
            writeFailed = try {
                change()
                false
            } catch (_: IOException) {
                true
            }
        }
    }

    ObsidianCard {
        SectionHeader(stringResource(R.string.protection))
        Row(
            Modifier.fillMaxWidth().heightIn(min = KitTokens.TouchTarget).clickable { showTimeout = true },
            horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Timer, null, tint = colors.primary)
            Column {
                Text(stringResource(R.string.auto_lock), style = MaterialTheme.typography.titleMedium)
                Text(timeoutText(settings.autoLockSeconds), color = colors.primary, style = MaterialTheme.typography.bodyMedium)
            }
        }
        HorizontalDivider()
        InlineToggleRow(stringResource(R.string.secure_screen), settings.secureScreen,
            subtitle = stringResource(R.string.secure_screen_detail)) { enabled ->
            persist { onSecureScreen(enabled) }
        }
        if (writeFailed) ErrorBanner(stringResource(R.string.prefs_error))
    }
    if (showTimeout) {
        FormSheet(stringResource(R.string.timeout_title), { showTimeout = false }) {
            Column(Modifier.selectableGroup()) {
                VaultSettings.timeouts.forEach { seconds ->
                    val selected = settings.autoLockSeconds == seconds
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = KitTokens.TouchTarget)
                            .selectable(selected, role = Role.RadioButton) {
                                showTimeout = false
                                persist { onTimeout(seconds) }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
                    ) {
                        RadioButton(selected, onClick = null)
                        Text(timeoutText(seconds))
                    }
                }
            }
            TextButton(onClick = { showTimeout = false }) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun timeoutText(seconds: Int) = when (seconds) {
    0 -> stringResource(R.string.timeout_immediately)
    30 -> stringResource(R.string.timeout_seconds, seconds)
    60 -> stringResource(R.string.timeout_one_minute)
    else -> stringResource(R.string.timeout_minutes, seconds / 60)
}

@Composable
internal fun VaultStatus(loadSummary: suspend () -> VaultSummary, revision: Int, changed: Int) {
    var attempt by remember { mutableIntStateOf(0) }
    var summary by remember { mutableStateOf<VaultSummary?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt, revision, changed) {
        summary = null
        failed = false
        try {
            summary = loadSummary()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    Column(Modifier.fillMaxWidth().testTag("screen_settings")) {
        val counts = summary
        when {
            failed -> ErrorBanner(stringResource(R.string.vault_error), stringResource(R.string.vault_error_details)) {
                attempt++
            }
            counts == null -> ObsidianCard {
                Row(horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
                    verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(KitTokens.IconSize), strokeWidth = 2.dp)
                    Text(stringResource(R.string.vault_loading))
                }
            }
            else -> ObsidianCard {
                StatusPill(stringResource(R.string.vault_open), Tone.OK)
                Text(stringResource(R.string.vault_encryption), style = MaterialTheme.typography.bodyMedium)
                Detail(stringResource(R.string.vault_counts, counts.servers, counts.accounts))
            }
        }
    }
}
