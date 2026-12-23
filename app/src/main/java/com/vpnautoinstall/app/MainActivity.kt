package com.vpnautoinstall.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnautoinstall.app.lock.BiometricHelper
import com.vpnautoinstall.app.ui.AppShell
import com.vpnautoinstall.app.ui.LockScreen
import com.vpnautoinstall.app.ui.VaultSummary
import com.vpnautoinstall.app.ui.rememberVaultDocuments
import com.vpnautoinstall.app.ui.theme.ObsidianAuroraTheme
import com.vpnautoinstall.app.ui.util.SecureScreen
import com.vpnautoinstall.app.ui.util.setScreenProtection
import com.vpnautoinstall.core.model.VaultSettings

class MainActivity : FragmentActivity() {
    private val container get() = (application as VpnAutoInstallApp).container
    private var authError by mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setScreenProtection(true)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val lock = container.lock
        val preferences = container.preferences
        val biometric = BiometricHelper(this, lock::onAuthenticationSucceeded) { authError = it }
        setContent {
            val locked by lock.isLocked.collectAsState()
            val settings by preferences.settings.collectAsStateWithLifecycle(VaultSettings())
            SecureScreen(window, locked || settings.secureScreen)
            ObsidianAuroraTheme {
                val documents = rememberVaultDocuments(locked)
                if (locked) {
                    LockScreen(
                        error = authError,
                        onUnlock = {
                            authError = null
                            biometric.authenticate()
                        },
                        onSetup = { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) },
                    )
                } else {
                    AppShell(
                        documents = documents,
                        settings = settings,
                        onLock = lock::lockNow,
                        onSecureScreen = preferences::setSecureScreen,
                        onTimeout = preferences::setAutoLock,
                        loadSummary = {
                            container.withVault { repository ->
                                val data = repository.load()
                                VaultSummary(data.servers.size, data.vultrAccounts.size)
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onStart() {
        container.lock.onForeground()
        super.onStart()
    }
}
