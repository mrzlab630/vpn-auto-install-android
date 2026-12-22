package com.vpnautoinstall.core.model

import kotlinx.serialization.Serializable

@Serializable
data class VpnSettings(
    val protocol: String,
    val port: Int? = null,
    val domain: String = "",
    val sni: String = "",
    val dns: List<String> = emptyList(),
    val mtu: Int? = null,
    val clientName: String = "",
)

@Serializable
data class Profile(
    val name: String,
    val protocol: String,
    val config: SecretString,
    val uri: SecretString? = null,
)

@Serializable
data class RemoteResult(
    val protocol: String,
    val profiles: List<Profile> = emptyList(),
    val publicKey: String? = null,
    val privateKey: SecretString? = null,
    val clientId: SecretString? = null,
    val subscriptionUrl: SecretString? = null,
)
