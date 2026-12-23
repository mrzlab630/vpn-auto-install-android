package com.vpnautoinstall.app.ui.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import com.vpnautoinstall.app.config.AppConfig.Clipboard
import java.security.MessageDigest
import java.util.UUID

object SensitiveClipboard {
    fun copy(context: Context, text: String) {
        val clipboard = checkNotNull(context.applicationContext.getSystemService(ClipboardManager::class.java))
        val id = UUID.randomUUID().toString()
        val fingerprint = digest(text)
        val clip = ClipData.newPlainText("VPN AutoInstall", text)
        clip.description.extras = PersistableBundle().apply {
            putString(Clipboard.COPY_ID_EXTRA, id)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            } else {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(clip)
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                val current = clipboard.primaryClip ?: return@postDelayed
                if (current.description.extras?.getString(Clipboard.COPY_ID_EXTRA) != id || current.itemCount != 1) {
                    return@postDelayed
                }
                val currentText = current.getItemAt(0).text ?: return@postDelayed
                if (!MessageDigest.isEqual(fingerprint, digest(currentText.toString()))) return@postDelayed
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    clipboard.clearPrimaryClip()
                } else {
                    clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            } catch (_: SecurityException) {
                // Android may forbid inspecting the clipboard while another app has focus.
            }
        }, Clipboard.CLEAR_DELAY_MS)
    }

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
}
