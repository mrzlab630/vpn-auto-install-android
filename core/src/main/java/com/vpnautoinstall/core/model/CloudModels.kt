package com.vpnautoinstall.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CloudMeta(
    val provider: String,
    val instanceId: String,
    val region: String,
    val plan: String,
    val accountId: String? = null,
)

@Serializable
data class VultrAccount(val id: String, val name: String, val apiKey: SecretString)

@Serializable
data class VultrRegion(val id: String, val city: String, val country: String, val continent: String = "")

@Serializable
data class VultrPlan(
    val id: String,
    @SerialName("vcpu_count") val vcpuCount: Int,
    val ram: Int,
    val disk: Int,
    val bandwidth: Int,
    @SerialName("monthly_cost") val monthlyCost: Double,
    val locations: List<String> = emptyList(),
)

@Serializable
data class VultrOs(val id: Int, val name: String, val arch: String, val family: String)

@Serializable
data class VultrSshKey(val id: String, val name: String, @SerialName("ssh_key") val sshKey: String)

@Serializable
data class VultrInstance(
    val id: String,
    val label: String,
    val region: String,
    val plan: String,
    val status: String,
    @SerialName("main_ip") val mainIp: String = "",
    @SerialName("power_status") val powerStatus: String = "",
    @SerialName("server_status") val serverStatus: String = "",
    @SerialName("default_password") val defaultPassword: SecretString? = null,
)
