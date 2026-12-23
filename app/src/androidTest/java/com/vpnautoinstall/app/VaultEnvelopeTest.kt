package com.vpnautoinstall.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vpnautoinstall.core.vault.VaultStore
import java.io.File
import java.nio.file.Files
import java.security.GeneralSecurityException
import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultEnvelopeTest {
    @Test fun authenticatedStoreRejectsRenamingTamperingAndTruncation() {
        val root = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val directory = Files.createTempDirectory(root.toPath(), "envelope-").toFile()
        val dek = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            val store = VaultStore(directory, dek)
            val payload = "Тест хранилища".encodeToByteArray()
            assertNull(store.read("source"))
            store.write("source", byteArrayOf(0))
            store.write("source", payload)
            assertEquals(setOf("source.vlt"), checkNotNull(directory.list()).toSet())
            assertArrayEquals(payload, VaultStore(directory, dek).read("source"))

            val source = File(directory, "source.vlt")
            val ciphertext = source.readBytes()
            assertArrayEquals("VLT1".encodeToByteArray(), ciphertext.copyOfRange(0, 4))
            File(directory, "other.vlt").writeBytes(ciphertext)
            assertThrows(GeneralSecurityException::class.java) { store.read("other") }

            ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 1).toByte()
            source.writeBytes(ciphertext)
            assertThrows(GeneralSecurityException::class.java) { store.read("source") }
            source.writeBytes(ciphertext.copyOf(31))
            assertThrows(GeneralSecurityException::class.java) { store.read("source") }
            assertEquals(setOf("source.vlt", "other.vlt"), checkNotNull(directory.list()).toSet())
        } finally {
            dek.fill(0)
            directory.deleteRecursively()
        }
    }
}
