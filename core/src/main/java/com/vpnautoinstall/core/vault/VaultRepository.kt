package com.vpnautoinstall.core.vault

import com.vpnautoinstall.core.deploy.InstallBundle
import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VultrAccount
import java.security.GeneralSecurityException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VaultData(
    val servers: List<ServerRecord> = emptyList(),
    val vultrAccounts: List<VultrAccount> = emptyList(),
    val proxy: ProxyConfig? = null,
    val installBundles: Map<String, InstallBundle> = emptyMap(),
)

/** One encrypted snapshot per commit, including all credentials. Call on an IO dispatcher. */
class VaultRepository(private val store: VaultStore) {
    fun load(): VaultData = read(STORE) ?: VaultData()
    fun save(data: VaultData) = write(STORE, data)

    // Keep host pins independent of snapshot replacements, including server removal.
    internal fun loadKnownHosts(): Map<String, String> = read<Map<String, String>>(KNOWN_HOSTS) ?: emptyMap()
    internal fun saveKnownHosts(data: Map<String, String>) = write(KNOWN_HOSTS, data)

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
        const val STORE = "vault"
        val json = Json { encodeDefaults = true }
    }
}
