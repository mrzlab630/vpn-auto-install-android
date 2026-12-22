package com.vpnautoinstall.core.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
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
class MasterKeyProvider(private val directory: File, private val alias: String = ALIAS) {
    fun openStore(): VaultStore = synchronized(keyLock) {
        val envelope = File(directory, "vault.key")
        val wrapped = readIfPresent(envelope)
        val keystore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val existing = keystore.getKey(alias, null) as? SecretKey
        if (existing == null && wrapped != null) {
            throw GeneralSecurityException("Vault master key missing")
        }
        if (wrapped == null && directory.listFiles()?.any { it.extension == "vlt" || it.name == KNOWN_HOSTS } == true) {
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
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec.build())
            generateKey()
        }
    }

    @Suppress("DEPRECATION")
    private fun requireHardware(key: SecretKey) {
        val factory = SecretKeyFactory.getInstance(key.algorithm, PROVIDER)
        val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
        if (!info.isInsideSecureHardware) {
            throw GeneralSecurityException("Hardware-backed AndroidKeyStore unavailable")
        }
    }

    private fun createDataKey(master: SecretKey, target: File): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, master)
        cipher.updateAAD(KEY_AAD)
        val dek = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            check(cipher.iv.size == IV_SIZE)
            writeAtomically(target, cipher.iv + cipher.doFinal(dek))
            return dek
        } catch (error: Exception) {
            dek.fill(0)
            throw error
        }
    }

    private fun unwrap(master: SecretKey, wrapped: ByteArray): ByteArray {
        if (wrapped.size != IV_SIZE + 32 + 16) throw GeneralSecurityException("Invalid key envelope")
        return Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(128, wrapped, 0, IV_SIZE))
            updateAAD(KEY_AAD)
            doFinal(wrapped, IV_SIZE, wrapped.size - IV_SIZE)
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "vpn.vault.master.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        val KEY_AAD = "vpnvault:v1:wrapped-dek".toByteArray()
        val keyLock = Any()
    }
}
