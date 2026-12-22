package com.vpnautoinstall.core.vault

import com.google.crypto.tink.subtle.AesGcmJce
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.GeneralSecurityException

internal const val KNOWN_HOSTS = "known_hosts.vault"

/** File format: VLT1 || Tink AES-GCM ciphertext (nonce || encrypted bytes || tag). */
class VaultStore(private val directory: File, dek: ByteArray) {
    init {
        require(dek.size == 32) { "Vault requires a 256-bit data key" }
    }

    private val aead = AesGcmJce(dek)

    private fun file(name: String): File {
        if (name == KNOWN_HOSTS) return File(directory, KNOWN_HOSTS)
        require(STORE_NAME.matches(name)) { "Invalid vault store name" }
        return File(directory, "$name.vlt")
    }

    private fun aad(name: String) = "vpnvault:v1:$name".toByteArray()

    fun write(storeName: String, plaintext: ByteArray) {
        val target = file(storeName)
        writeAtomically(target, MAGIC + aead.encrypt(plaintext, aad(storeName)))
    }

    /** Only an absent file denotes an empty store. Never treat an invalid file as empty. */
    fun read(storeName: String): ByteArray? {
        val encoded = readIfPresent(file(storeName)) ?: return null
        if (encoded.size < MAGIC.size + 12 + 16 ||
            !encoded.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)
        ) throw GeneralSecurityException("Invalid vault format")
        return aead.decrypt(encoded.copyOfRange(MAGIC.size, encoded.size), aad(storeName))
    }

    private companion object {
        val MAGIC = "VLT1".toByteArray()
        val STORE_NAME = Regex("[A-Za-z0-9_-]{1,64}")
    }
}

internal fun readIfPresent(file: File): ByteArray? = try {
    Files.readAllBytes(file.toPath())
} catch (_: NoSuchFileException) {
    null
}

/** Both the wrapped DEK and the payload use the same ciphertext-only commit protocol. */
internal fun writeAtomically(target: File, ciphertext: ByteArray) {
    val directory = requireNotNull(target.parentFile)
    Files.createDirectories(directory.toPath())
    val temp = File.createTempFile(".${target.name}.", ".tmp", directory)
    try {
        FileOutputStream(temp).use {
            it.write(ciphertext)
            it.fd.sync()
        }
        try {
            Files.move(temp.toPath(), target.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            if (!temp.renameTo(target)) throw IOException("Vault replacement failed")
        }
    } finally {
        temp.delete()
    }
}
