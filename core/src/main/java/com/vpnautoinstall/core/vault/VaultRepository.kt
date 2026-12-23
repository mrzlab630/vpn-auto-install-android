package com.vpnautoinstall.core.vault

import com.vpnautoinstall.core.config.CoreConfig.Vault
import com.vpnautoinstall.core.deploy.InstallBundle
import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VultrAccount
import java.security.GeneralSecurityException
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VaultSshKey(
    val name: String,
    val privateKey: SecretString,
    val passphrase: SecretString? = null,
    val id: String = UUID.randomUUID().toString(),
)

@Serializable
data class VaultData(
    val servers: List<ServerRecord> = emptyList(),
    val vultrAccounts: List<VultrAccount> = emptyList(),
    val proxy: ProxyConfig? = null,
    val installBundles: Map<String, InstallBundle> = emptyMap(),
    val sshKeys: List<VaultSshKey> = emptyList(),
) {
    // Include keys previously generated for Vultr, without duplicating them in the snapshot.
    fun availableSshKeys(): List<VaultSshKey> = (sshKeys + servers.mapNotNull { server ->
        server.sshPrivateKey?.let { VaultSshKey(server.name, it, server.sshPassphrase, "server:${server.id}") }
    }).distinctBy { it.privateKey }
}

/** One encrypted snapshot per commit, including all credentials. Call on an IO dispatcher. */
class VaultRepository(private val store: VaultStore) {
    fun load(): VaultData = read(Vault.SERVERS_STORE) ?: VaultData()
    fun save(data: VaultData) = write(Vault.SERVERS_STORE, data)

    // Keep host pins independent of snapshot replacements, including server removal.
    internal fun loadKnownHosts(): Map<String, String> = read<Map<String, String>>(Vault.KNOWN_HOSTS_STORE) ?: emptyMap()
    internal fun saveKnownHosts(data: Map<String, String>) = write(Vault.KNOWN_HOSTS_STORE, data)

    private inline fun <reified T : Any> read(name: String): T? {
        val bytes = store.read(name) ?: return null
        return try {
            json.decodeFromString<T>(bytes.decodeToString(throwOnInvalidSequence = true))
        } catch (_: IllegalArgumentException) {
            // Decoder exceptions can include a fragment of the decrypted input.
            throw GeneralSecurityException("Invalid vault data")
        } finally {
            bytes.fill(0)
        }
    }

    private inline fun <reified T : Any> write(name: String, data: T) {
        val bytes = json.encodeToString(data).encodeToByteArray()
        try {
            store.write(name, bytes)
        } finally {
            bytes.fill(0)
        }
    }

    private companion object {
        val json = Json { encodeDefaults = true }
    }
}
