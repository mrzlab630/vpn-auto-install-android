package com.vpnautoinstall.app.ui.diagnostics

import com.vpnautoinstall.core.model.CloudMeta
import com.vpnautoinstall.core.model.RealityTransport
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.util.displayLabel
import java.net.InetAddress

internal data class ServerRow(
    val id: String,
    val name: String,
    val host: String,
    val protocol: VpnProtocol?,
    val profiles: List<String>,
    val address: String = host,
    val cloud: CloudMeta? = null,
    val cloudOnly: Boolean = false,
    val hasSsh: Boolean = false,
    val xhttp: Boolean = false,
    val running: Boolean? = null,
) {
    val vultr get() = cloud?.provider == "vultr"
    val label get() = when {
        cloudOnly -> "Только облако · без профилей"
        protocol == VpnProtocol.VLESS_REALITY && xhttp -> "VLESS XHTTP"
        protocol != null -> protocol.displayLabel
        else -> "Только SSH · без профилей"
    }
}

internal data class CloudRef(
    val cloud: CloudMeta,
    val name: String,
    val mainIp: String,
    val ipv6: String,
    val running: Boolean,
) {
    constructor(accountId: String, server: VultrInstance) : this(
        CloudMeta("vultr", server.id, server.region, server.plan, accountId),
        server.displayName, server.mainIp, server.ipv6, server.ready(false),
    )

    fun matches(meta: CloudMeta?, host: String): Boolean {
        // Never reassign an explicitly linked server by recycled IP.
        if (meta != null) {
            if (meta.provider != "vultr" || !meta.accountId.isNullOrBlank() && meta.accountId != cloud.accountId) return false
            if (meta.instanceId.isNotBlank()) return meta.instanceId == cloud.instanceId
        }
        return ServerLibrary.matchesAddress(host, mainIp, ipv6)
    }
}

internal val ServerRecord.hasSsh: Boolean
    get() = sshPassword?.isEmpty() == false || sshPrivateKey?.isEmpty() == false

internal object ServerLibrary {
    private fun normalized(host: String): String {
        val raw = host.trim().removeSurrounding("[", "]").lowercase()
        if (raw.isEmpty() || raw == "0.0.0.0") return ""
        if (':' !in raw || raw.any { it !in "0123456789abcdef:." }) return raw
        // Numeric IPv6 literals only: canonicalize compressed forms without doing DNS.
        val ipv6 = runCatching { InetAddress.getByName(raw) }.getOrNull() ?: return ""
        return if (ipv6.isAnyLocalAddress) "" else ipv6.hostAddress.orEmpty()
    }

    fun matchesAddress(host: String, vararg addresses: String): Boolean {
        val value = normalized(host)
        return value.isNotEmpty() && addresses.any { value == normalized(it) }
    }

    fun local(record: ServerRecord) = ServerRow(
        record.id, record.name, record.displayHost,
        VpnProtocol.entries.firstOrNull { it.id == record.protocolLabel },
        record.result?.profiles.orEmpty().map { it.name },
        address = record.host, cloud = record.cloud, hasSsh = record.hasSsh,
        xhttp = record.settings?.realityTransport == RealityTransport.XHTTP,
    )

    // Keep individual record ids for diagnostics and QR export, but only one card per linked VPS.
    fun cards(rows: List<ServerRow>): List<List<ServerRow>> = rows.groupBy { row ->
        val meta = row.cloud
        if (row.vultr && meta != null && !meta.accountId.isNullOrBlank() && meta.instanceId.isNotBlank()) {
            meta.accountId to meta.instanceId
        } else null to row.id
    }.values.toList()

    fun merge(local: List<ServerRow>, cloud: List<CloudRef>): List<ServerRow> {
        val inventory = cloud.associateBy { it.cloud.accountId to it.cloud.instanceId }
        val linked = mutableSetOf<Pair<String?, String>>()
        val rows = local.map { row ->
            val meta = row.cloud
            val match = if (meta != null && !meta.accountId.isNullOrBlank() && meta.instanceId.isNotBlank()) {
                if (row.vultr) inventory[meta.accountId to meta.instanceId] else null
            } else inventory.values.singleOrNull { it.matches(meta, row.address) }
            if (match == null) row else {
                linked += match.cloud.accountId to match.cloud.instanceId
                row.copy(cloud = match.cloud, running = match.running)
            }
        }
        return rows + inventory.filterKeys { it !in linked }.values.map { ref ->
            ServerRow(
                "cloud:${ref.cloud.accountId}:${ref.cloud.instanceId}", ref.name,
                ref.mainIp.takeUnless { it.isBlank() || it == "0.0.0.0" } ?: ref.ipv6.ifBlank { "Ожидаем IP" },
                null, emptyList(), cloud = ref.cloud, cloudOnly = true, running = ref.running,
            )
        }
    }
}
