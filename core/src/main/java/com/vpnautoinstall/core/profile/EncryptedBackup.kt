package com.vpnautoinstall.core.profile

import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.ServerRecord
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BackupException : GeneralSecurityException("Неверная парольная фраза или повреждённый бэкап.")

object EncryptedBackup {
    private val magic = "VPNBK1".encodeToByteArray()
    private const val VERSION: Byte = 1
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val TAG_SIZE = 16
    private const val MIN_ITERATIONS = 210_000
    // Reject pathological work factors before doing any work on unauthenticated input.
    private const val MAX_ITERATIONS = 2_000_000
    private val aad = "vpnbackup:v1".encodeToByteArray()
    private val random = SecureRandom()
    private val json = Json { encodeDefaults = true }

    fun encryptBackup(
        records: List<ServerRecord>,
        passphrase: SecretString,
        iterations: Int = MIN_ITERATIONS,
    ): ByteArray {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS && !passphrase.isEmpty())
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val iv = ByteArray(IV_SIZE).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, passphrase, iterations, salt, iv)
        val plain = json.encodeToString(records).encodeToByteArray()
        return try {
            val encrypted = cipher.doFinal(plain)
            ByteBuffer.allocate(magic.size + 1 + 4 + salt.size + iv.size + encrypted.size)
                .put(magic).put(VERSION).putInt(iterations).put(salt).put(iv).put(encrypted).array()
        } finally {
            plain.fill(0)
        }
    }

    fun decryptBackup(payload: ByteArray, passphrase: SecretString): List<ServerRecord> = try {
        val input = ByteBuffer.wrap(payload)
        require(ByteArray(magic.size).also { input.get(it) }.contentEquals(magic))
        require(input.get() == VERSION)
        val iterations = input.int
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS && !passphrase.isEmpty())
        val salt = ByteArray(SALT_SIZE).also { input.get(it) }
        val iv = ByteArray(IV_SIZE).also { input.get(it) }
        require(input.remaining() >= TAG_SIZE)
        val cipher = cipher(Cipher.DECRYPT_MODE, passphrase, iterations, salt, iv)
        val plain = cipher.doFinal(payload, input.position(), input.remaining())
        try {
            json.decodeFromString<List<ServerRecord>>(plain.decodeToString(throwOnInvalidSequence = true))
        } finally {
            plain.fill(0)
        }
    } catch (_: Exception) {
        // Do not leak provider, parser or credential details via nested exception messages.
        throw BackupException()
    }

    private fun cipher(
        mode: Int,
        passphrase: SecretString,
        iterations: Int,
        salt: ByteArray,
        iv: ByteArray,
    ): Cipher {
        val chars = passphrase.reveal().toCharArray()
        val spec = try {
            PBEKeySpec(chars, salt, iterations, 256)
        } finally {
            chars.fill('\u0000')
        }
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, iv))
                updateAAD(aad)
            }
        } finally {
            key.fill(0)
        }
    }
}
