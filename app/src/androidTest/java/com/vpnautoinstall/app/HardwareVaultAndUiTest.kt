package com.vpnautoinstall.app

import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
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
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

/** Probe independently of the production key and provider. Unexpected Keystore errors fail the test. */
@Suppress("DEPRECATION")
internal fun secureHardwareAvailable(): Boolean {
    val alias = "vpn.vault.probe.${UUID.randomUUID()}"
    val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    try {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec)
            generateKey()
        }
        val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore")
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        return if (Build.VERSION.SDK_INT >= 31) {
            info.securityLevel in setOf(
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
                KeyProperties.SECURITY_LEVEL_STRONGBOX,
                KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE,
            )
        } else info.isInsideSecureHardware
    } finally {
        keystore.deleteEntry(alias)
    }
}

@RunWith(AndroidJUnit4::class)
class HardwareVaultAndUiTest {

    private fun collectTexts(node: android.view.accessibility.AccessibilityNodeInfo?, out: MutableSet<String>) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            collectTexts(node.getChild(i), out)
        }
    }

    private fun waitForRenderedTexts(expected: List<String>, timeoutMs: Long = 5_000L): Set<String> {
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var found = emptySet<String>()
        while (SystemClock.uptimeMillis() < deadline) {
            val allTexts = linkedSetOf<String>()
            collectTexts(uiAutomation.rootInActiveWindow, allTexts)
            uiAutomation.windows?.forEach { window -> collectTexts(window.root, allTexts) }
            found = expected.filter { target -> allTexts.any { it.contains(target) } }.toSet()
            if (found.size == expected.size) return found
            SystemClock.sleep(100)
        }
        return found
    }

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
            val expectedTexts = listOf("VPN AutoInstall", "Хранилище закрыто", "Разблокировать")
            val found = waitForRenderedTexts(expectedTexts)
            assertEquals("Expected Russian lock-screen UI text to render", expectedTexts.toSet(), found)
        }
    }

    @Suppress("DEPRECATION")
    @Test fun hardwareWrappedKeyReopensVaultAndRejectsTamperAndWrongStore() {
        Assume.assumeTrue("Device Keystore lacks secure hardware", secureHardwareAvailable())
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
            if (Build.VERSION.SDK_INT >= 31) {
                assertTrue(info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                    info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX)
                if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)) {
                    assertEquals(KeyProperties.SECURITY_LEVEL_STRONGBOX, info.securityLevel)
                }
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
