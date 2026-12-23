package com.vpnautoinstall.core.model

import com.vpnautoinstall.core.cloud.CreatedInstance
import com.vpnautoinstall.core.vault.VaultData
import com.vpnautoinstall.core.vault.VaultSshKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretStringTest {
    private val secret = SecretString("not-for-logs")

    @Test fun redactsDirectAndNestedValues() {
        assertEquals("••••••", secret.toString())
        assertEquals("••••••", SecretString("").toString())
        assertEquals("not-for-logs", secret.reveal())
        val record = ServerRecord(name = "test", host = "example.org", sshPassword = secret)
        assertFalse(record.toString().contains(secret.reveal()))
        assertFalse(Profile("a", "WireGuard", secret).toString().contains(secret.reveal()))
        assertFalse(VultrAccount("1", "test", secret).toString().contains(secret.reveal()))
    }

    @Test fun credentialsStayRedactedInCloudResultsAndVaultSnapshots() {
        val result = RemoteResult("vless_reality", privateKey = secret, clientId = secret, subscriptionUrl = secret)
        val server = ServerRecord(
            name = "test", host = "example.org", sshPrivateKey = secret, sshPassphrase = secret, result = result,
        )
        val snapshot = VaultData(servers = listOf(server), sshKeys = listOf(VaultSshKey("ssh", secret, secret)))
        val instance = VultrInstance("1", "test", "ams", "vc2", "active", defaultPassword = secret)
        for (value in listOf(snapshot, instance, CreatedInstance("1", secret))) {
            assertFalse(value.toString().contains(secret.reveal()))
        }
    }

    @Test fun proxyOmitsUserInfoAndPassword() {
        val proxy = ProxyConfig(ProxyType.SOCKS5, "admin:pass@localhost", 1080, "alice", secret)
        assertFalse(proxy.toString().contains("alice"))
        assertFalse(proxy.toString().contains("admin:pass"))
        assertFalse(proxy.toString().contains(secret.reveal()))
    }

    @Test fun serverLabelTracksInstalledProtocolThenSettingsThenSsh() {
        val ssh = ServerRecord(name = "test", host = "example.org")
        assertTrue(ssh.sshOnly)
        assertEquals("SSH", ssh.protocolLabel)
        val vpn = ssh.copy(settings = VpnSettings("WireGuard"))
        assertFalse(vpn.sshOnly)
        assertEquals("WireGuard", vpn.protocolLabel)
        assertEquals("VLESS", vpn.copy(result = RemoteResult("VLESS")).protocolLabel)
    }
}
