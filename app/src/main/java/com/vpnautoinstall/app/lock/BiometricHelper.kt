package com.vpnautoinstall.app.lock

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.MainThread
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.vpnautoinstall.app.R
import java.util.UUID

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

    private var cancelConfirmation: (() -> Unit)? = null

    // AndroidX Biometric 1.1 stores its callback in an activity-scoped ViewModel,
    // even for Fragment prompts. Use a fresh activity instance, not a second
    // prompt on the unlock activity. A late credential result belongs only to it.
    @MainThread
    fun confirmIdentity(title: String, subtitle: String, onResult: (IdentityResult) -> Unit) {
        cancelIdentity()
        val key = "identity:${UUID.randomUUID()}"
        lateinit var launcher: ActivityResultLauncher<Intent>
        var completed = false
        fun complete(result: IdentityResult) {
            if (completed) return
            completed = true
            cancelConfirmation = null
            launcher.unregister()
            onResult(result)
        }
        launcher = activity.activityResultRegistry.register(
            key, ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            val outcome = when (result.resultCode) {
                Activity.RESULT_OK -> IdentityResult.Verified
                Activity.RESULT_CANCELED -> IdentityResult.Cancelled
                else -> IdentityResult.Failed(IdentityError.entries.getOrNull(
                    result.resultCode - Activity.RESULT_FIRST_USER,
                ) ?: IdentityError.UNKNOWN)
            }
            complete(outcome)
        }
        cancelConfirmation = { complete(IdentityResult.Cancelled) }
        try {
            launcher.launch(Intent(activity, activity.javaClass).setAction(IdentityPrompt.ACTION)
                .putExtra(Intent.EXTRA_TITLE, title).putExtra(Intent.EXTRA_TEXT, subtitle))
        } catch (_: RuntimeException) {
            complete(IdentityResult.Failed(IdentityError.UNAVAILABLE))
        }
    }

    @MainThread
    fun cancelIdentity() {
        val cancel = cancelConfirmation
        cancelConfirmation = null
        cancel?.invoke()
    }
}

/** Only hosted by the private, for-result invocation of MainActivity. */
internal class IdentityPrompt(
    private val activity: FragmentActivity,
    private val request: IdentityConfirmationGate.Request,
) {
    companion object {
        const val ACTION = "com.vpnautoinstall.app.CONFIRM_IDENTITY"
    }

    private var finished = false
    private var usingCredential = false
    private val credentials = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (usingCredential) finish(result.resultCode == Activity.RESULT_OK)
    }

    private val prompt = BiometricPrompt(
        activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (!usingCredential) finish(true)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (finished || usingCredential) return
                when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED -> finish(false)
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                        confirmCredentials()
                    } else finish(false)
                    BiometricPrompt.ERROR_LOCKOUT -> fail(IdentityError.LOCKOUT)
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> fail(IdentityError.LOCKOUT_PERMANENT)
                    BiometricPrompt.ERROR_HW_NOT_PRESENT, BiometricPrompt.ERROR_NO_BIOMETRICS -> fail(IdentityError.NO_HARDWARE)
                    BiometricPrompt.ERROR_HW_UNAVAILABLE,
                    BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED -> fail(IdentityError.UNAVAILABLE)
                    BiometricPrompt.ERROR_TIMEOUT -> fail(IdentityError.TIMEOUT)
                    else -> fail(IdentityError.UNKNOWN)
                }
            }
        },
    )

    fun start() {
        if (finished) return
        try {
            val info = BiometricPrompt.PromptInfo.Builder().setTitle(request.title).setSubtitle(request.subtitle)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                info.setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            } else {
                val status = BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG)
                if (status != BiometricManager.BIOMETRIC_SUCCESS) {
                    if (activity.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true) {
                        confirmCredentials()
                    } else if (status == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ||
                        status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
                    ) fail(IdentityError.NO_HARDWARE) else fail(IdentityError.UNAVAILABLE)
                    return
                }
                info.setAllowedAuthenticators(BIOMETRIC_STRONG)
                    .setNegativeButtonText(activity.getString(R.string.auth_credentials))
            }
            prompt.authenticate(info.build())
        } catch (_: RuntimeException) {
            fail(IdentityError.UNAVAILABLE)
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmCredentials() {
        usingCredential = true
        try {
            val intent = activity.getSystemService(KeyguardManager::class.java)
                ?.createConfirmDeviceCredentialIntent(request.title, request.subtitle)
            if (intent == null) fail(IdentityError.UNAVAILABLE) else credentials.launch(intent)
        } catch (_: RuntimeException) {
            fail(IdentityError.UNAVAILABLE)
        }
    }

    fun cancel() {
        if (!finished) {
            finish(false)
            prompt.cancelAuthentication()
        }
    }

    private fun fail(error: IdentityError) = complete(Activity.RESULT_FIRST_USER + error.ordinal)

    private fun finish(verified: Boolean) = complete(if (verified) Activity.RESULT_OK else Activity.RESULT_CANCELED)

    private fun complete(code: Int) {
        if (finished) return
        finished = true
        activity.setResult(code)
        activity.finish()
    }
}
