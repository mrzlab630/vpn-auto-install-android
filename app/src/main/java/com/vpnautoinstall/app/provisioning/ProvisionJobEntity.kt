package com.vpnautoinstall.app.provisioning

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.vpnautoinstall.app.config.AppConfig.Provisioning
import com.vpnautoinstall.core.cloud.VultrOrder
import com.vpnautoinstall.core.model.TlsMode
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.model.VpnSettings
import java.util.UUID

/** No API keys, passwords, private keys, installation output or server response bodies in Room. */
@Entity(tableName = "provision_jobs", indices = [Index(value = ["jobTag"], unique = true)])
data class ProvisionJobEntity(
    val accountId: String,
    val hostname: String,
    val region: String,
    val plan: String,
    val osId: Int,
    val enableIpv6: Boolean,
    val useSshKey: Boolean,
    val protocol: String,
    val domain: String,
    val usesAcme: Boolean,
    val acmeEmail: String = "",
    @PrimaryKey val jobId: String = UUID.randomUUID().toString(),
    val jobTag: String = "vpnai-$jobId",
    val createdAt: Long = System.currentTimeMillis(),
    val state: ProvisionJobState = ProvisionJobState.CREATED,
    val instanceId: String? = null,
    val keyId: String = "",
    val purchaseAttempted: Boolean = false,
    val ipv4: String = "",
    val ipv6: String = "",
    val dnsConfirmed: Boolean = false,
    val pendingFingerprint: String? = null,
    val approvedFingerprint: String? = null,
    val resumeState: ProvisionJobState? = null,
    val error: String? = null,
) {
    fun order() = VultrOrder(region, plan, osId, hostname, enableIpv6)

    fun settings() = VpnSettings(
        protocol = protocol,
        domain = domain,
        realityDest = if (protocol == VpnProtocol.VLESS_REALITY.id) domain else "",
        tlsMode = if (usesAcme) TlsMode.ACME else TlsMode.SELF_SIGNED,
        acmeEmail = acmeEmail,
    )

    fun step() = (resumeState ?: state).step
    fun progress() = "[${step()}/${Provisioning.PROGRESS_MAX}] ${state.title}"
}
