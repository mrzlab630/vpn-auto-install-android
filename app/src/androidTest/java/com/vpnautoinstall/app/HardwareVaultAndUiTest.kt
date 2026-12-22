package com.vpnautoinstall.app

import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vpnautoinstall.core.vault.MasterKeyProvider
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HardwareVaultAndUiTest {

    @Test fun launchIsSecureAndStartsLocked() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.onActivity { activity ->
                val flags = activity.window.attributes.flags
                assertTrue(
                    "FLAG_SECURE must be enabled by default on MainActivity",
                    flags and WindowManager.LayoutParams.FLAG_SECURE != 0,
                )
                assertNotNull(activity.window.decorView)
                val app = activity.application as VpnAutoInstallApp
                assertTrue("App must start locked", app.container.lock.isLocked.value)
                app.container.scriptAssembler.verifyChecksums()
            }
        }
    }

    @Suppress("DEPRECATION")
    @Test fun hardwareWrappedKeyReopensVaultAndRejectsTamperAndWrongStore() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "vpn.vault.test.${UUID.randomUUID()}"
        val directory = File(context.noBackupFilesDir, alias)
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val payload = "Тест хранилища".encodeToByteArray()
            MasterKeyProvider(directory, alias).openStore().write("source", payload)
            val key = keystore.getKey(alias, null) as SecretKey
            assertNull(key.encoded)
            val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore")
                .getKeySpec(key, KeyInfo::class.java) as KeyInfo
            assertTrue(info.isInsideSecureHardware)
            if (Build.VERSION.SDK_INT >= 31 &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)) {
                assertEquals(KeyProperties.SECURITY_LEVEL_STRONGBOX, info.securityLevel)
            }

            val reopened = MasterKeyProvider(directory, alias).openStore()
            assertArrayEquals(payload, reopened.read("source"))
            val source = File(directory, "source.vlt")
            val ciphertext = source.readBytes()
            File(directory, "other.vlt").writeBytes(ciphertext)
            assertThrows(GeneralSecurityException::class.java) { reopened.read("other") }

            ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 1).toByte()
            source.writeBytes(ciphertext)
            assertThrows(GeneralSecurityException::class.java) { reopened.read("source") }
        } finally {
            directory.deleteRecursively()
            keystore.deleteEntry(alias)
        }
    }
}
