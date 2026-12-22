package com.vpnautoinstall.core.cloud

import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.VultrInstance
import com.vpnautoinstall.core.model.VultrOs
import com.vpnautoinstall.core.model.VultrPlan
import com.vpnautoinstall.core.model.VultrRegion

data class AccountInfo(val name: String, val balance: Double, val pendingCharges: Double)
data class VultrOrder(val region: String, val plan: String, val osId: Int, val hostname: String, val enableIpv6: Boolean)
data class CreatedInstance(val instanceId: String, val defaultPassword: SecretString)

/** Blocking operations. Run off the main thread, including retries. */
interface VultrApi {
    fun account(): AccountInfo
    fun listInstances(): List<VultrInstance>
    fun regions(): List<VultrRegion>
    fun plans(): List<VultrPlan>
    fun availablePlans(regionId: String): List<String>
    fun images(): List<VultrOs>
    fun registerKey(publicKey: String): String
    fun createInstance(order: VultrOrder, jobTag: String, keyId: String = ""): CreatedInstance
    fun getInstance(instanceId: String): VultrInstance
    fun deleteInstance(instanceId: String): Boolean
    fun findZone(domain: String): String?
    fun upsertDns(zone: String, domain: String, ipv4: String, ipv6: String = "")
}
