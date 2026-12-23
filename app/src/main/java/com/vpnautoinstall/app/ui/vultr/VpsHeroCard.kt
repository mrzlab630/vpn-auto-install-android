package com.vpnautoinstall.app.ui.vultr

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.util.SensitiveClipboard
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.probe.RegionCatalog
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VpsHeroCard(server: VultrInstance, price: Double?, checkedFlag: String?) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val flag = checkedFlag.orEmpty().ifBlank { RegionCatalog.flagForVultrRegion(server.region) }
    var expanded by remember(server.id) { mutableStateOf(false) }
    var copied by remember(server.id, server.mainIp) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(copied) {
        if (copied == true) {
            delay(2_000)
            copied = null
        }
    }
    Surface(shape = KitTokens.CardShape, border = KitTokens.Border, color = colors.surfaceContainerHigh) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = KitTokens.CardPadding, vertical = KitTokens.CompactGap),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("$flag ${server.displayName}".trimStart(), style = type.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                StatusPill("${server.status} · ${server.region.uppercase(Locale.ROOT)} · ${money(price)}/мес.", Tone.CLOUD)
            }
            Text("${server.plan} · ${server.vcpuCount} vCPU · ${server.ram} МБ · ${server.disk} ГБ",
                style = type.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val ip = server.mainIp.takeUnless { it.isBlank() || it == "0.0.0.0" }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = KitTokens.TouchTarget)) {
                    Text(ip ?: "Ожидаем IP", fontFamily = FontFamily.Monospace, style = type.bodyMedium)
                    if (ip != null) {
                        IconButton(onClick = {
                            copied = try {
                                SensitiveClipboard.copy(context, ip)
                                true
                            } catch (_: RuntimeException) {
                                false
                            }
                        }, modifier = Modifier.size(KitTokens.TouchTarget)) {
                            Icon(if (copied == true) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                if (copied == true) "IPv4 скопирован" else "Скопировать IPv4", tint = colors.primary)
                        }
                    }
                }
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.heightIn(min = KitTokens.TouchTarget)) {
                    Text(if (expanded) "Свернуть" else "Подробности")
                }
            }
            if (copied == false) ErrorBanner("Не удалось скопировать IPv4.")
            if (expanded) {
                HorizontalDivider()
                if (server.ipv6.isNotBlank() && server.ipv6 != "::") KeyValueCopyRow("IPv6", server.ipv6)
                KeyValueCopyRow("ОС", server.os)
                KeyValueCopyRow("ID Vultr", server.id)
            }
        }
    }
}
