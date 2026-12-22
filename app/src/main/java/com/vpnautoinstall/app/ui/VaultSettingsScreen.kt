package com.vpnautoinstall.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.theme.Aurora
import com.vpnautoinstall.core.model.VaultSettings
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class VaultSummary(val servers: Int, val accounts: Int)

@Composable
fun VaultSettingsScreen(
    settings: VaultSettings,
    onSecureScreen: suspend (Boolean) -> Unit,
    onTimeout: suspend (Int) -> Unit,
    loadSummary: suspend () -> VaultSummary,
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

    VaultStatus(loadSummary)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.protection), style = MaterialTheme.typography.titleMedium)
        Surface(
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable { showTimeout = true }.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Timer, null, tint = colors.primary)
                    Column {
                        Text(stringResource(R.string.auto_lock), style = MaterialTheme.typography.titleMedium)
                        Text(timeoutText(settings.autoLockSeconds), color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().toggleable(settings.secureScreen, role = Role.Switch) { enabled ->
                        persist { onSecureScreen(enabled) }
                    }.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.VisibilityOff, null, tint = colors.primary)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.secure_screen), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.secure_screen_detail),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Switch(checked = settings.secureScreen, onCheckedChange = null)
                }
            }
        }
        if (writeFailed) Text(stringResource(R.string.prefs_error), color = colors.error)
    }
    if (showTimeout) {
        AlertDialog(
            onDismissRequest = { showTimeout = false },
            title = { Text(stringResource(R.string.timeout_title)) },
            text = {
                Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                    VaultSettings.timeouts.forEach { seconds ->
                        val selected = settings.autoLockSeconds == seconds
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected, role = Role.RadioButton) {
                                    showTimeout = false
                                    persist { onTimeout(seconds) }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected, onClick = null)
                            Text(timeoutText(seconds))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimeout = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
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
private fun VaultStatus(loadSummary: suspend () -> VaultSummary) {
    var attempt by remember { mutableIntStateOf(0) }
    var summary by remember { mutableStateOf<VaultSummary?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        try {
            summary = loadSummary()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    val colors = MaterialTheme.colorScheme
    val counts = summary
    val accent = if (failed) colors.error else Aurora.Success
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (counts == null && !failed) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.vault_loading))
            } else {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (failed) colors.errorContainer else Aurora.SuccessContainer,
                ) {
                    Icon(
                        if (failed) Icons.Outlined.ErrorOutline else Icons.Outlined.Security,
                        null,
                        Modifier.padding(12.dp),
                        tint = accent,
                    )
                }
                Column {
                    Text(
                        stringResource(if (failed) R.string.vault_error else R.string.vault_open),
                        color = accent,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (counts != null) {
                        Text(stringResource(R.string.vault_encryption), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(R.string.vault_counts, counts.servers, counts.accounts),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        Text(stringResource(R.string.vault_error_details), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
        }
    }
}
