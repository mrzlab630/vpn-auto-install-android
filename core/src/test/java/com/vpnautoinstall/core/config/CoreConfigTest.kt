package com.vpnautoinstall.core.config

import com.vpnautoinstall.core.config.CoreConfig.Backup
import com.vpnautoinstall.core.config.CoreConfig.Probe
import com.vpnautoinstall.core.config.CoreConfig.Profile
import com.vpnautoinstall.core.config.CoreConfig.Scripts
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.config.CoreConfig.Vault
import com.vpnautoinstall.core.config.CoreConfig.Vultr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoreConfigTest {
    @Test fun vaultV1UsesOneSnapshotAndAnIndependentPinStore() {
        assertEquals("AndroidKeyStore", Vault.KEYSTORE_PROVIDER)
        assertEquals("vpn.vault.master.v1", Vault.MASTER_KEY_ALIAS)
        assertEquals("AES/GCM/NoPadding", Vault.WRAP_TRANSFORMATION)
        assertEquals(32, Vault.DEK_BYTES)
        assertEquals(12, Vault.IV_BYTES)
        assertEquals(16, Vault.GCM_TAG_BYTES)
        assertEquals("vpnvault:v1:wrapped-dek", Vault.WRAPPED_DEK_AAD)
        assertEquals("VLT1", Vault.FILE_MAGIC)
        assertEquals("vpnvault:v1:", Vault.STORE_AAD_PREFIX)
        assertEquals("[A-Za-z0-9_-]{1,64}", Vault.STORE_NAME_REGEX)
        assertEquals("vault", Vault.SERVERS_STORE)
        assertEquals("vault", Vault.CLOUD_STORE)
        assertEquals("vault", Vault.VULTR_KEY_STORE)
        assertEquals("known_hosts.vault", Vault.KNOWN_HOSTS_STORE)
    }

    @Test fun backupV1EnvelopeAndWorkFactor() {
        assertEquals("VPNBK1", Backup.MAGIC)
        assertEquals(1, Backup.VERSION.toInt())
        assertEquals(16, Backup.SALT_BYTES)
        assertEquals(12, Backup.IV_BYTES)
        assertEquals(16, Backup.TAG_BYTES)
        assertEquals(210_000, Backup.DEFAULT_ITERATIONS)
        assertEquals(210_000, Backup.MIN_ITERATIONS)
        assertEquals(2_000_000, Backup.MAX_ITERATIONS)
        assertEquals("vpnbackup:v1", Backup.AAD)
    }

    @Test fun probeBudgetsAndWireValues() {
        assertEquals(4_000, Probe.TCP_TIMEOUT_MS)
        assertEquals(5_000, Probe.TLS_BUDGET_MS)
        assertEquals(3_000, Probe.QUIC_REPLY_TIMEOUT_MS)
        assertEquals(1_200, Probe.QUIC_DATAGRAM_BYTES)
        assertEquals(0x0a0a0a0a, Probe.QUIC_RESERVED_VERSION)
        assertEquals(4, Probe.FLEET_PERMITS)
        assertEquals(2_500L, Probe.GEOIP_TIMEOUT_MS)
        assertEquals(8_192L, Probe.GEOIP_MAX_BYTES)
        assertEquals(listOf("h2", "http/1.1"), Probe.ALPN_PROTOCOLS)
    }

    @Test fun sshTimeoutsAndFraming() {
        assertEquals(22, Ssh.DEFAULT_PORT)
        assertEquals(15_000, Ssh.CONNECT_TIMEOUT_MS)
        assertEquals(30_000L, Ssh.ACTION_TIMEOUT_MS)
        assertEquals(900_000L, Ssh.INSTALL_TIMEOUT_MS)
        assertEquals(4_096, Ssh.DETECT_OUTPUT_CAP_BYTES)
        assertEquals(32_768, Ssh.RECOVERY_FILE_CAP_BYTES)
        assertEquals(300_000, Ssh.RECOVERY_OUTPUT_CAP_BYTES)
        assertEquals("___HY2_RESULT_BEGIN___", Ssh.RESULT_BEGIN_MARKER)
        assertEquals("___HY2_RESULT_END___", Ssh.RESULT_END_MARKER)
        assertEquals("___HY2_SUDO_PASSWORD___", Ssh.SUDO_PROMPT_MARKER)
        assertEquals("___HY2_SUDO_READY___", Ssh.SUDO_READY_MARKER)
    }

    @Test fun profileLimits() {
        assertEquals(2_953, Profile.QR_MAX_BYTES)
        assertEquals(1, Profile.MIN_PROFILES)
        assertEquals(100, Profile.MAX_PROFILES)
        assertEquals(443, Profile.DEFAULT_LISTEN_PORT)
    }

    @Test fun vultrRequestsUseTheProviderPageSize() {
        assertEquals("https://api.vultr.com/v2", Vultr.PRODUCTION_BASE_URL)
        assertEquals(3, Vultr.MAX_RETRY_ATTEMPTS)
        assertNull(Vultr.PAGE_SIZE)
        assertEquals(1_000, Vultr.MAX_PAGES)
        assertEquals(setOf("vc2", "vhf", "vhp", "voc", "vx1"), Vultr.ALLOWED_PLAN_FAMILIES)
        assertEquals(45_000L, Vultr.CALL_TIMEOUT_MS)
        assertEquals(10_000L, Vultr.CONNECT_TIMEOUT_MS)
        assertEquals(10_000L, Vultr.READ_TIMEOUT_MS)
        assertEquals(10_000L, Vultr.WRITE_TIMEOUT_MS)
    }

    @Test fun pinnedAssetHashesAreUnchanged() {
        val expected = mapOf(
            "remote_common.sh" to "66e1a0e8dad58f4aec3387128a1395861ce81785c7b069adb33debe6e3f7498a",
            "remote_detect.sh" to "886af7ac3a106dbabd1d7b04b74c29469cdb17a82cee56893f178b2d27460a02",
            "remote_install_naive.sh" to "693ceb87212f224ceb61269ce43a0dce536c2f0acf75b38759f2505b70c1c97f",
            "remote_install.sh" to "450ab47ac07c9b6ebd55cead909cdbc707562f5f542a17ba1d82dd0e10359772",
            "remote_install_xray.sh" to "1049a8f9c247e6b83b486078fc4ec077cbf45e8973f4139c82a45ded7a25554e",
        )
        assertEquals(expected, Scripts.EXPECTED_SHA256)
    }
}
