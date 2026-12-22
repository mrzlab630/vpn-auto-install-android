package com.vpnautoinstall.core.model

import java.net.Inet6Address
import java.net.InetAddress
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CloudMeta(
    val provider: String,
    val instanceId: String,
    val region: String,
    val plan: String,
    val accountId: String? = null,
    val provisioning: Boolean = false,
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
    val hostname: String = "",
    val tags: List<String> = emptyList(),
    @SerialName("v6_main_ip") val ipv6: String = "",
    val os: String = "",
    @SerialName("vcpu_count") val vcpuCount: Int = 0,
    val ram: Int = 0,
    val disk: Int = 0,
    @SerialName("monthly_cost") val monthlyCost: Double? = null,
) {
    val displayName get() = hostname.ifBlank { label.ifBlank { id } }

    fun ready(enableIpv6: Boolean): Boolean =
        status == "active" && powerStatus == "running" && serverStatus == "ok" &&
            validIpv4(mainIp) && (!enableIpv6 || validIpv6(ipv6))
}

internal fun validIpv4(value: String) = value != "0.0.0.0" && value.split('.').let { parts ->
    parts.size == 4 && parts.all { part ->
        part.length in 1..3 && part.all { it in '0'..'9' } && part.toInt() in 0..255
    }
}

internal fun validIpv6(value: String): Boolean {
    if (':' !in value || !value.matches(Regex("[0-9a-fA-F:.]+"))) return false
    val address = runCatching { InetAddress.getByName(value) }.getOrNull()
    return address is Inet6Address && !address.isAnyLocalAddress
}
