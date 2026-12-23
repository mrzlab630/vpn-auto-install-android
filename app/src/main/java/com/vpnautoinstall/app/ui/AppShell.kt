package com.vpnautoinstall.app.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.config.AppConfig.Ui
import com.vpnautoinstall.app.lock.IdentityConfirmationGate
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.deploy.DirectDeployWizardScreen
import com.vpnautoinstall.app.ui.diagnostics.DiagnosticsViewModel
import com.vpnautoinstall.app.ui.diagnostics.ServerDiagnosticsScreen
import com.vpnautoinstall.app.ui.qr.QrExportScreen
import com.vpnautoinstall.app.ui.vultr.VultrSection
import com.vpnautoinstall.app.ui.vultr.VultrViewModel
import com.vpnautoinstall.core.model.VaultSettings

private enum class Tab(@StringRes val title: Int, val icon: ImageVector, val tag: String) {
    Servers(R.string.servers, Icons.Outlined.Dns, "tab_servers"),
    Vultr(R.string.vultr, Icons.Outlined.CloudQueue, "tab_vultr"),
    Settings(R.string.settings, Icons.Outlined.Settings, "tab_settings"),
}

@Composable
internal fun AppShell(
    identityGate: IdentityConfirmationGate,
    isUnlocked: () -> Boolean,
    documents: VaultDocuments,
    settings: VaultSettings,
    onLock: () -> Unit,
    onSecureScreen: suspend (Boolean) -> Unit,
    onTimeout: suspend (Int) -> Unit,
    loadSummary: suspend () -> VaultSummary,
) {
    val vultrVm: VultrViewModel = viewModel()
    val diagnostics: DiagnosticsViewModel = viewModel()
    val cloudSnapshot = vultrVm.cloudSnapshot
    LaunchedEffect(cloudSnapshot) { diagnostics.syncCloudCache(cloudSnapshot) }
    var vaultRev by remember { mutableIntStateOf(0) }
    val revision = documents.revision + vaultRev
    fun vaultChanged() { vaultRev++ }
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
    fun openCloud(accountId: String, instanceId: String) {
        select(Tab.Vultr)
        vultrVm.openInstance(accountId, instanceId)
    }
    BackHandler(enabled = selected != Tab.Servers) { selected = Tab.Servers }
    val colors = MaterialTheme.colorScheme
    val accent = if (selected == Tab.Vultr) colors.secondary else colors.primary
    val indicator = if (selected == Tab.Vultr) colors.secondaryContainer else colors.primaryContainer
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= Ui.NAV_RAIL_BREAKPOINT_DP.dp
        Scaffold(
            bottomBar = {
                if (!wide) {
                    NavigationBar(modifier = Modifier.testTag("nav_bar"),
                        containerColor = colors.surfaceContainer, tonalElevation = 0.dp) {
                        Tab.entries.forEach { tab ->
                            NavigationBarItem(
                                modifier = Modifier.testTag(tab.tag),
                                selected = tab == selected,
                                onClick = { select(tab) },
                                icon = { Icon(tab.icon, null) },
                                label = {
                                    Text(stringResource(tab.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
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
            CompositionLocalProvider(LocalAppToast provides documents.toast) {
                Box(Modifier.fillMaxSize().padding(padding)) {
                    Row(Modifier.fillMaxSize()) {
                        if (wide) {
                            NavigationRail(
                                modifier = Modifier.testTag("nav_rail"),
                                containerColor = colors.surfaceContainer,
                                windowInsets = WindowInsets(0, 0, 0, 0),
                            ) {
                                Spacer(Modifier.height(KitTokens.ScreenPadding))
                                Tab.entries.forEach { tab ->
                                    NavigationRailItem(
                                        modifier = Modifier.testTag(tab.tag),
                                        selected = tab == selected,
                                        onClick = { select(tab) },
                                        icon = { Icon(tab.icon, null) },
                                        label = {
                                            Text(stringResource(tab.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        },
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
                                    VultrSection(onLock, ::openQr, vultrVm, identityGate, isUnlocked,
                                        documents, revision, ::vaultChanged)
                                } else if (selected == Tab.Servers && direct) {
                                    DirectDeployWizardScreen(onExit = { direct = false }, onLock = onLock, onQr = { openQr(it) })
                                } else if (selected == Tab.Servers && inspected != null) {
                                    ServerDiagnosticsScreen(inspected, onBack = { inspectedId = null }, onLock = onLock,
                                        onQr = { openQr(inspected, it) }, onOpenVultr = ::openCloud, onVaultChanged = ::vaultChanged)
                                } else if (selected == Tab.Servers) {
                                    ServersScreen(revision, cloudSnapshot, vultrVm::requestInstances, onLock,
                                        onDeploy = { direct = true }, onQr = { openQr(it) }, onInspect = { inspectedId = it },
                                        onOpenCloud = ::openCloud, diagnostics = diagnostics)
                                } else {
                                    Column(
                                        Modifier.screenWidth()
                                            .verticalScroll(rememberScrollState()).padding(KitTokens.ScreenPadding),
                                        verticalArrangement = Arrangement.spacedBy(KitTokens.ListGap),
                                    ) {
                                        ScreenHeader(stringResource(selected.title), onLock)
                                        VaultSettingsScreen(documents, settings, onSecureScreen, onTimeout, loadSummary,
                                            vultrVm, ::vaultChanged)
                                    }
                                }
                            }
                        }
                    }
                    AppToastOverlay(
                        documents.toast,
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                }
            }
        }
    }
}
