package com.vpnautoinstall.app.lock

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.vpnautoinstall.app.R

/** Recreate with the activity so AndroidX can reconnect callbacks across configuration changes. */
class BiometricHelper(
    private val activity: FragmentActivity,
    private val onSuccess: () -> Unit,
    private val onError: (Int) -> Unit,
) {
    private val credentials = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) onSuccess()
    }

    private val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> confirmCredentials()
                    BiometricPrompt.ERROR_CANCELED, BiometricPrompt.ERROR_USER_CANCELED -> Unit
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
                    BiometricPrompt.ERROR_HW_UNAVAILABLE,
                    -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                        confirmCredentials()
                    } else {
                        onError(R.string.auth_unavailable)
                    }
                    else -> onError(R.string.auth_unavailable)
                }
            }
        },
    )

    fun authenticate() {
        val manager = BiometricManager.from(activity)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.auth_title))
            .setSubtitle(activity.getString(R.string.auth_subtitle))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val allowed = BIOMETRIC_STRONG or DEVICE_CREDENTIAL
            if (manager.canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
                onError(if (hasCredential()) R.string.auth_unavailable else R.string.auth_setup)
                return
            }
            info.setAllowedAuthenticators(allowed)
        } else {
            // The combined strong + credential prompt is unsupported on Android 8–10.
            if (manager.canAuthenticate(BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
                confirmCredentials()
                return
            }
            info.setAllowedAuthenticators(BIOMETRIC_STRONG)
                .setNegativeButtonText(activity.getString(R.string.auth_credentials))
        }
        prompt.authenticate(info.build())
    }

    private fun hasCredential() =
        activity.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    @Suppress("DEPRECATION")
    private fun confirmCredentials() {
        val intent = activity.getSystemService(KeyguardManager::class.java)
            ?.createConfirmDeviceCredentialIntent(activity.getString(R.string.auth_title), null)
        if (intent == null) onError(R.string.auth_setup) else credentials.launch(intent)
    }
}
