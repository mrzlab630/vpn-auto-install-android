package com.vpnautoinstall.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ProxyType { SOCKS5, HTTP, SOCKS5H }

@Serializable
data class ProxyConfig(
    val type: ProxyType,
    val host: String,
    val port: Int,
    val username: String? = null,
    val password: SecretString? = null,
) {
    // Hosts can themselves contain userinfo; omit the address and both credentials.
    override fun toString() = "ProxyConfig(type=$type, port=$port, credentials=••••••)"
}
