package com.vpnautoinstall.core.vault

import com.google.crypto.tink.subtle.AesGcmJce
import com.vpnautoinstall.core.model.SecretString
import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VultrAccount
import java.io.File
import java.security.GeneralSecurityException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = ByteArray(32) { it.toByte() }
    private val store by lazy { VaultStore(folder.root, key) }
    private val file get() = File(folder.root, "vault.vlt")
    private val plaintext = "private-key-example".encodeToByteArray()

    @Test fun roundTripReplacesCiphertextWithFreshNonceAndNoTempFiles() {
        assertNull(store.read("vault"))
        store.write("vault", plaintext)
        val first = file.readBytes()
        assertArrayEquals("VLT1".encodeToByteArray(), first.copyOf(4))
        assertArrayEquals(
            plaintext,
            AesGcmJce(key).decrypt(first.copyOfRange(4, first.size), "vpnvault:v1:vault".encodeToByteArray()),
        )
        assertFalse(first.decodeToString().contains(plaintext.decodeToString()))
        store.write("vault", plaintext)
        assertFalse(first.contentEquals(file.readBytes()))
        assertArrayEquals(plaintext, VaultStore(folder.root, key).read("vault"))
        store.write("vault", byteArrayOf())
        assertArrayEquals(byteArrayOf(), store.read("vault"))
        assertEquals(listOf(file), folder.root.listFiles()!!.toList())
    }

    @Test fun rejectsRebindingToAnotherStoreOrKey() {
        store.write("vault", plaintext)
        file.copyTo(File(folder.root, "other.vlt"))
        assertThrows(GeneralSecurityException::class.java) { store.read("other") }
        assertThrows(GeneralSecurityException::class.java) { VaultStore(folder.root, ByteArray(32)).read("vault") }
    }

    @Test fun rejectsInvalidMagicTruncationOrModifiedCiphertext() {
        store.write("vault", plaintext)
        val original = file.readBytes()
        for (index in listOf(0, 4, 16, original.lastIndex)) {
            file.writeBytes(original.copyOf().apply { this[index] = this[index].inc() })
            assertThrows(GeneralSecurityException::class.java) { store.read("vault") }
        }
        file.writeBytes(original.copyOf(3))
        assertThrows(GeneralSecurityException::class.java) { store.read("vault") }
    }

    @Test fun refusesTraversalOrShortDataKey() {
        assertThrows(IllegalArgumentException::class.java) { store.write("../bad", plaintext) }
        assertThrows(IllegalArgumentException::class.java) { VaultStore(folder.root, ByteArray(16)) }
    }

    @Test fun repositoryPersistsAndRestoresSecretsWithoutPlaintextFiles() {
        val repository = VaultRepository(store)
        assertEquals(VaultData(), repository.load())
        val secret = SecretString(plaintext.decodeToString())
        val snapshot = VaultData(
            servers = listOf(ServerRecord(name = "Стокгольм", host = "example.org", sshPassword = secret)),
            vultrAccounts = listOf(VultrAccount("account", "test", secret)),
        )
        repository.save(snapshot)
        assertEquals(snapshot, VaultRepository(VaultStore(folder.root, key)).load())
        assertFalse(file.readBytes().decodeToString().contains(secret.reveal()))
    }

    @Test fun repositoryDecodeErrorDoesNotExposeInput() {
        store.write("vault", plaintext)
        val error = assertThrows(GeneralSecurityException::class.java) { VaultRepository(store).load() }
        assertFalse(error.stackTraceToString().contains(plaintext.decodeToString()))
    }
}
