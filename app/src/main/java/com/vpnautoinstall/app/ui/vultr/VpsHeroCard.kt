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
import androidx.compose.ui.unit.sp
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
    val toast = LocalAppToast.current
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val flag = checkedFlag.orEmpty().ifBlank { RegionCatalog.flagForVultrRegion(server.region) }
    var expanded by remember(server.id) { mutableStateOf(false) }
    var copyCount by remember(server.id, server.mainIp) { mutableIntStateOf(0) }
    LaunchedEffect(copyCount) {
        if (copyCount > 0) {
            delay(2_000)
            copyCount = 0
        }
    }
    ObsidianCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap)) {
            FlagBadge(flag, cloud = true)
            Column(Modifier.weight(1f)) {
                Text(server.displayName, style = type.titleMedium, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${server.region.uppercase(Locale.ROOT)} · ${money(price)}/мес",
                    style = type.bodyMedium, color = colors.onSurfaceVariant)
            }
            StatusPill(server.status, Tone.CLOUD)
        }
        Text("${server.plan} · ${server.vcpuCount} vCPU · ${server.ram} МБ · ${server.disk} ГБ",
            style = type.bodyMedium, color = colors.onSurfaceVariant)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val ip = server.mainIp.takeUnless { it.isBlank() || it == "0.0.0.0" }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = KitTokens.TouchTarget)) {
                Text(ip ?: "Ожидаем IP", fontFamily = FontFamily.Monospace, style = type.bodyMedium)
                if (ip != null) {
                    IconButton(onClick = {
                        try {
                            SensitiveClipboard.copy(context, ip)
                            copyCount++
                            toast.show("IPv4 скопирован", ToastTone.OK)
                        } catch (_: RuntimeException) {
                            copyCount = 0
                            toast.show("Не удалось скопировать IPv4", ToastTone.ERROR)
                        }
                    }, modifier = Modifier.size(KitTokens.TouchTarget)) {
                        Icon(if (copyCount > 0) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            if (copyCount > 0) "IPv4 скопирован" else "Скопировать IPv4", tint = colors.primary)
                    }
                }
            }
            TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier.heightIn(min = KitTokens.TouchTarget)) {
                Text(if (expanded) "Свернуть" else "Подробности")
            }
        }
        if (expanded) {
            RuleDivider()
            if (server.ipv6.isNotBlank() && server.ipv6 != "::") KeyValueCopyRow("IPv6", server.ipv6)
            KeyValueCopyRow("ОС", server.os)
            KeyValueCopyRow("ID Vultr", server.id)
        }
    }
}
