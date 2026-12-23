package com.vpnautoinstall.core.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import com.vpnautoinstall.core.config.CoreConfig.Vault
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/** The non-exportable master key wraps a random 256-bit data key, never the vault payload. */
class MasterKeyProvider(private val directory: File, private val alias: String = Vault.MASTER_KEY_ALIAS) {
    fun openStore(): VaultStore = synchronized(keyLock) {
        val envelope = File(directory, "vault.key")
        val wrapped = readIfPresent(envelope)
        val keystore = KeyStore.getInstance(Vault.KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keystore.getKey(alias, null) as? SecretKey
        if (existing == null && wrapped != null) {
            throw GeneralSecurityException("Vault master key missing")
        }
        if (wrapped == null && directory.listFiles()?.any {
                it.extension == "vlt" || it.name == Vault.KNOWN_HOSTS_STORE
            } == true
        ) {
            throw GeneralSecurityException("Wrapped data key missing")
        }

        val master = existing ?: createMasterKey()
        requireHardware(master)
        val dek = if (wrapped == null) createDataKey(master, envelope) else unwrap(master, wrapped)
        try {
            VaultStore(directory, dek)
        } finally {
            dek.fill(0)
        }
    }

    private fun createMasterKey(): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // StrongBox is optional, even on devices with Android 9+.
            } catch (_: ProviderException) {
                // Some vendors surface hardware unavailability as a provider error.
            } catch (_: KeyStoreException) {
                // Retry using the standard hardware-backed AndroidKeyStore path.
            }
        }
        return generate(strongBox = false)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            spec.setUnlockedDeviceRequired(false)
            if (strongBox) spec.setIsStrongBoxBacked(true)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, Vault.KEYSTORE_PROVIDER).run {
            init(spec.build())
            generateKey()
        }
    }

    @Suppress("DEPRECATION")
    private fun requireHardware(key: SecretKey) {
        val factory = SecretKeyFactory.getInstance(key.algorithm, Vault.KEYSTORE_PROVIDER)
        val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
        val hardware = if (Build.VERSION.SDK_INT >= 31) {
            info.securityLevel in setOf(
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
                KeyProperties.SECURITY_LEVEL_STRONGBOX,
                KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE,
            )
        } else {
            info.isInsideSecureHardware
        }
        if (!hardware) {
            throw GeneralSecurityException("Hardware-backed AndroidKeyStore unavailable")
        }
    }

    private fun createDataKey(master: SecretKey, target: File): ByteArray {
        val cipher = Cipher.getInstance(Vault.WRAP_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, master)
        cipher.updateAAD(KEY_AAD)
        val dek = ByteArray(Vault.DEK_BYTES).also { SecureRandom().nextBytes(it) }
        try {
            check(cipher.iv.size == Vault.IV_BYTES)
            writeAtomically(target, cipher.iv + cipher.doFinal(dek))
            return dek
        } catch (error: Exception) {
            dek.fill(0)
            throw error
        }
    }

    private fun unwrap(master: SecretKey, wrapped: ByteArray): ByteArray {
        if (wrapped.size != Vault.IV_BYTES + Vault.DEK_BYTES + Vault.GCM_TAG_BYTES) {
            throw GeneralSecurityException("Invalid key envelope")
        }
        return Cipher.getInstance(Vault.WRAP_TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(Vault.GCM_TAG_BYTES * 8, wrapped, 0, Vault.IV_BYTES))
            updateAAD(KEY_AAD)
            doFinal(wrapped, Vault.IV_BYTES, wrapped.size - Vault.IV_BYTES)
        }
    }

    private companion object {
        val KEY_AAD = Vault.WRAPPED_DEK_AAD.toByteArray()
        val keyLock = Any()
    }
}
