package com.vpnautoinstall.app.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.config.AppConfig.Ui
import com.vpnautoinstall.app.ui.deploy.DirectDeployWizardScreen
import com.vpnautoinstall.app.ui.diagnostics.ServerDiagnosticsScreen
import com.vpnautoinstall.app.ui.qr.QrExportScreen
import com.vpnautoinstall.app.ui.vultr.VultrSection
import com.vpnautoinstall.core.model.VaultSettings

private enum class Tab(@StringRes val title: Int, val icon: ImageVector) {
    Servers(R.string.servers, Icons.Outlined.Dns),
    Vultr(R.string.vultr, Icons.Outlined.CloudQueue),
    Settings(R.string.settings, Icons.Outlined.Settings),
}

@Composable
internal fun AppShell(
    documents: VaultDocuments,
    settings: VaultSettings,
    onLock: () -> Unit,
    onSecureScreen: suspend (Boolean) -> Unit,
    onTimeout: suspend (Int) -> Unit,
    loadSummary: suspend () -> VaultSummary,
) {
    var selected by rememberSaveable { mutableStateOf(Tab.Servers) }
    var direct by rememberSaveable { mutableStateOf(false) }
    var inspectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var qr by rememberSaveable { mutableStateOf<String?>(null) }
    var qrIndex by rememberSaveable { mutableStateOf(0) }
    fun openQr(id: String, index: Int = 0) {
        qrIndex = index
        qr = id
    }
    fun select(tab: Tab) {
        qr = null
        inspectedId = null
        selected = tab
    }
    BackHandler(enabled = selected != Tab.Servers) { selected = Tab.Servers }
    val colors = MaterialTheme.colorScheme
    val accent = if (selected == Tab.Vultr) colors.secondary else colors.primary
    val indicator = if (selected == Tab.Vultr) colors.secondaryContainer else colors.primaryContainer
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= Ui.NAV_RAIL_BREAKPOINT_DP.dp
        Scaffold(
            snackbarHost = { SnackbarHost(documents.snackbar) },
            bottomBar = {
                if (!wide) {
                    NavigationBar(containerColor = colors.surfaceContainerLowest, tonalElevation = 0.dp) {
                        Tab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = tab == selected,
                                onClick = { select(tab) },
                                icon = { Icon(tab.icon, null) },
                                label = { Text(stringResource(tab.title)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = accent,
                                    selectedTextColor = accent,
                                    indicatorColor = indicator,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (wide) {
                    NavigationRail(
                        containerColor = colors.surfaceContainerLowest,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        Spacer(Modifier.height(20.dp))
                        Tab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = tab == selected,
                                onClick = { select(tab) },
                                icon = { Icon(tab.icon, null) },
                                label = { Text(stringResource(tab.title)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = accent,
                                    selectedTextColor = accent,
                                    indicatorColor = indicator,
                                ),
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    key(selected) {
                        val serverId = qr
                        val inspected = inspectedId
                        if (serverId != null) {
                            QrExportScreen(serverId, documents, onBack = { qr = null }, onLock = onLock, initialIndex = qrIndex)
                        } else if (selected == Tab.Vultr) {
                            VultrSection(onLock, onQr = { openQr(it) })
                        } else if (selected == Tab.Servers && direct) {
                            DirectDeployWizardScreen(onExit = { direct = false }, onLock = onLock, onQr = { openQr(it) })
                        } else if (selected == Tab.Servers && inspected != null) {
                            ServerDiagnosticsScreen(inspected, onBack = { inspectedId = null }, onLock = onLock,
                                onQr = { openQr(inspected, it) })
                        } else {
                            Column(
                                Modifier.widthIn(max = Ui.CONTENT_MAX_WIDTH_DP.dp).fillMaxWidth()
                                    .verticalScroll(rememberScrollState()).padding(Ui.SCREEN_PADDING_DP.dp),
                                verticalArrangement = Arrangement.spacedBy(Ui.SECTION_GAP_DP.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.app_name),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = accent,
                                        )
                                        Text(
                                            stringResource(selected.title),
                                            style = MaterialTheme.typography.headlineLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    IconButton(onClick = onLock) {
                                        Icon(Icons.Outlined.Lock, stringResource(R.string.lock_now), tint = colors.onSurfaceVariant)
                                    }
                                }
                                if (selected == Tab.Servers) {
                                    ServersScreen(documents.revision, onDeploy = { direct = true },
                                        onQr = { openQr(it) }, onInspect = { inspectedId = it })
                                } else VaultSettingsScreen(documents, settings, onSecureScreen, onTimeout, loadSummary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmptyState(
    icon: ImageVector,
    tint: Color,
    container: Color,
    @StringRes title: Int,
    @StringRes description: Int,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(shape = MaterialTheme.shapes.large, color = container) {
                Icon(icon, null, Modifier.padding(18.dp).size(36.dp), tint)
            }
            Spacer(Modifier.height(20.dp))
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(description),
                modifier = Modifier.widthIn(max = 340.dp),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
