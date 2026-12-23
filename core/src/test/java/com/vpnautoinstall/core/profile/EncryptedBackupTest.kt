package com.vpnautoinstall.core.profile

import com.vpnautoinstall.core.model.*
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class EncryptedBackupTest {
    private val passphrase = SecretString("длинная парольная фраза 🔐")
    private val records = listOf(
        ServerRecord(
            name = "Работа", host = "server.example", sshPassword = SecretString("secret-login"),
            sshPrivateKey = SecretString("private-pem"), settings = VpnSettings("vless_reality"),
            result = RemoteResult("vless_reality", privateKey = SecretString("do-not-disclose")),
        ),
    )

    @Test fun randomizedPortableEnvelopeRestoresCompleteRecords() {
        val a = EncryptedBackup.encryptBackup(records, passphrase)
        val b = EncryptedBackup.encryptBackup(records, passphrase)
        assertEquals("VPNBK1", a.copyOfRange(0, 6).decodeToString())
        assertEquals(1, a[6].toInt())
        assertEquals(210_000, ByteBuffer.wrap(a).getInt(7))
        assertFalse(a.copyOfRange(11, 27).contentEquals(b.copyOfRange(11, 27)))
        assertFalse(a.copyOfRange(27, 39).contentEquals(b.copyOfRange(27, 39)))
        assertFalse(a.decodeToString().contains("secret-login"))
        assertEquals(records, EncryptedBackup.decryptBackup(a, passphrase))
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackup.encryptBackup(records, passphrase, 209_999)
        }
    }

    @Test fun wrongPasswordBadHeaderAndTamperingAllHaveOneSanitizedFailure() {
        val encrypted = EncryptedBackup.encryptBackup(records, passphrase, 210_001)
        fun failure(payload: ByteArray, password: SecretString = passphrase): String? {
            val error = assertThrows(BackupException::class.java) {
                EncryptedBackup.decryptBackup(payload, password)
            }
            assertNull(error.cause)
            assertFalse("secret-login" in error.message.orEmpty())
            return error.message
        }
        val expected = failure(encrypted, SecretString("wrong-password"))
        for (index in listOf(0, 6, 10, 11, 27, 39, encrypted.lastIndex)) {
            val changed = encrypted.copyOf()
            changed[index] = (changed[index].toInt() xor 1).toByte()
            assertEquals(expected, failure(changed))
        }
        assertEquals(expected, failure(encrypted.copyOf(20)))
        assertEquals(expected, failure(ByteBuffer.wrap(encrypted.copyOf()).putInt(7, Int.MAX_VALUE).array()))
    }
}
