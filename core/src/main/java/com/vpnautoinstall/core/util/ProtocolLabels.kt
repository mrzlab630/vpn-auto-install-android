package com.vpnautoinstall.core.util

import com.vpnautoinstall.core.model.VpnProtocol

/** Display text only. Serialized protocol IDs stay unchanged. */
val VpnProtocol.displayLabel: String
    get() = when (this) {
        VpnProtocol.HYSTERIA2 -> "Hysteria 2"
        VpnProtocol.VLESS_REALITY -> "VLESS REALITY"
        VpnProtocol.NAIVEPROXY -> "NaiveProxy"
    }

fun protocolLabel(id: String): String = VpnProtocol.entries.firstOrNull { it.id == id }?.displayLabel ?: id
