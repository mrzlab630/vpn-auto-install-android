package com.vpnautoinstall.core.vault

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
)

/** One encrypted snapshot per commit, including all credentials. Call on an IO dispatcher. */
class VaultRepository(private val store: VaultStore) {
    fun load(): VaultData {
        val bytes = store.read(STORE) ?: return VaultData()
        return try {
            json.decodeFromString<VaultData>(bytes.decodeToString(throwOnInvalidSequence = true))
        } catch (_: IllegalArgumentException) {
            // Decoder exceptions can include a fragment of the decrypted input.
            throw GeneralSecurityException("Invalid vault data")
        } finally {
            bytes.fill(0)
        }
    }

    fun save(data: VaultData) {
        val bytes = json.encodeToString(data).encodeToByteArray()
        try {
            store.write(STORE, bytes)
        } finally {
            bytes.fill(0)
        }
    }

    private companion object {
        const val STORE = "vault"
        val json = Json { encodeDefaults = true }
    }
}
