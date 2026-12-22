package com.vpnautoinstall.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.ui.deploy.DirectDeployViewModel
import com.vpnautoinstall.app.ui.deploy.DirectStep
import com.vpnautoinstall.app.ui.vultr.Detail
import com.vpnautoinstall.app.ui.vultr.Panel
import com.vpnautoinstall.core.model.VpnProtocol
import kotlinx.coroutines.CancellationException

private data class ServerRow(val id: String, val name: String, val host: String, val protocol: String, val count: Int)

@Composable
internal fun ServersScreen(
    revision: Int,
    onDeploy: () -> Unit,
    onQr: (String) -> Unit,
    vm: DirectDeployViewModel = viewModel(),
) {
    val container = (LocalContext.current.applicationContext as VpnAutoInstallApp).container
    val active by container.provisioning.active.collectAsStateWithLifecycle()
    var servers by remember { mutableStateOf<List<ServerRow>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision, active, vm.savedId, attempt) {
        failed = false
        try {
            servers = container.withVault { repository ->
                repository.load().servers.map { record ->
                    val protocol = when (record.protocolLabel) {
                        VpnProtocol.HYSTERIA2.id -> "Hysteria 2"
                        VpnProtocol.VLESS_REALITY.id -> "VLESS REALITY"
                        VpnProtocol.NAIVEPROXY.id -> "NaiveProxy"
                        else -> "SSH"
                    }
                    ServerRow(record.id, record.name, record.host, protocol, record.result?.profiles.orEmpty().size)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    Button(onClick = onDeploy, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Add, null)
        Spacer(Modifier.width(8.dp))
        Text(if (vm.step == DirectStep.PROGRESS) "Ход установки SSH" else "Установить VPN по SSH")
    }
    when {
        failed -> {
            Text(stringResource(R.string.vault_error), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
        }
        servers == null -> CircularProgressIndicator()
        servers.isNullOrEmpty() -> EmptyState(
            Icons.Outlined.Dns, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer,
            R.string.no_servers, R.string.servers_hint,
        )
        else -> servers.orEmpty().forEach { server ->
            Panel {
                Text(server.name, style = MaterialTheme.typography.titleLarge)
                Detail("${server.host} · ${server.protocol}")
                if (server.count > 0) {
                    OutlinedButton(onClick = { onQr(server.id) }) { Text("Показать QR · ${server.count}") }
                }
            }
        }
    }
}
