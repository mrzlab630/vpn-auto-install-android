package com.vpnautoinstall.app.ui.util

import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

fun Window.setScreenProtection(enabled: Boolean) {
    if (enabled) addFlags(FLAG_SECURE) else clearFlags(FLAG_SECURE)
}

@Composable
fun SecureScreen(window: Window, enabled: Boolean) {
    SideEffect { window.setScreenProtection(enabled) }
}
