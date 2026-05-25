package com.crystaldelta.safespaces.utils

import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Possible outcomes from a biometric authentication attempt.
 * Mirrors the iOS BiometricAuthService result enum.
 */
enum class BiometricResult {
    SUCCESS,
    CANCELLED_BY_USER,
    FAILED,
    LOCKED,
    NOT_ENROLLED,
    NOT_AVAILABLE,
    PASSCODE_NOT_SET,
    FALLBACK
}

object BiometricUtils {

    private const val TAG = "BiometricUtils"

    /**
     * Walks the [ContextWrapper] chain to locate the hosting [FragmentActivity].
     * Compose's LocalContext.current is typically a ContextThemeWrapper, not the
     * Activity itself, so a simple cast will fail.
     */
    private fun findActivity(context: Context): FragmentActivity? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is FragmentActivity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    /**
     * Returns true if the device has biometric hardware AND the user has enrolled
     * at least one biometric credential (fingerprint / face).
     */
    fun canAuthenticate(context: Context): Boolean {
        val result = BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        Log.d(TAG, "canAuthenticate result=$result")
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Returns a [BiometricResult] describing why biometrics are unavailable.
     * Only meaningful when [canAuthenticate] returns false.
     */
    fun getUnavailableReason(context: Context): BiometricResult {
        return when (BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricResult.NOT_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE   -> BiometricResult.NOT_AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricResult.NOT_AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BiometricResult.NOT_AVAILABLE
            else -> BiometricResult.NOT_AVAILABLE
        }
    }

    /**
     * Shows the biometric prompt and returns a detailed [BiometricResult].
     *
     * @param context       Any context — the [FragmentActivity] will be resolved
     *                      automatically by walking the ContextWrapper chain.
     * @param onResult      Callback with the authentication result.
     * @param retryOnFail   If true, will automatically retry once on a transient failure
     *                      (mirrors the iOS retry-once behaviour).
     */
    fun authenticate(
        context: Context,
        onResult: (BiometricResult) -> Unit,
        retryOnFail: Boolean = true
    ) {
        val activity = findActivity(context) ?: run {
            Log.e(TAG, "Could not find FragmentActivity from context: $context")
            onResult(BiometricResult.NOT_AVAILABLE)
            return
        }
        Log.d(TAG, "Launching biometric prompt on activity: $activity")
        val executor = ContextCompat.getMainExecutor(activity)

        val callback = object : BiometricPrompt.AuthenticationCallback() {

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                Log.d(TAG, "Authentication succeeded")
                onResult(BiometricResult.SUCCESS)
            }

            override fun onAuthenticationFailed() {
                // Called for a single failed attempt (e.g., finger not recognised).
                // The system keeps the dialog open; we only act on error (below).
                Log.d(TAG, "Single attempt failed — system will keep prompting")
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                Log.w(TAG, "Authentication error ($errorCode): $errString")
                val result = mapErrorCode(errorCode)

                // Retry once on transient failure / lockout, just like iOS
                if (retryOnFail && (result == BiometricResult.FAILED || result == BiometricResult.LOCKED)) {
                    Log.d(TAG, "Retrying authentication once…")
                    authenticate(context, onResult, retryOnFail = false)
                    return
                }
                onResult(result)
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock SafeSpaces")
            .setSubtitle("Authenticate to access your session")
            .setNegativeButtonText("Cancel")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(info)
    }

    // ─── legacy convenience overload (2-callback) ──────────────────────

    /**
     * Simple authenticate with just success / fail callbacks.
     */
    fun authenticate(
        context: Context,
        onSuccess: () -> Unit,
        onFail: () -> Unit
    ) {
        authenticate(context, onResult = { result ->
            if (result == BiometricResult.SUCCESS) onSuccess() else onFail()
        })
    }

    // ─── helpers ────────────────────────────────────────────────────────

    private fun mapErrorCode(errorCode: Int): BiometricResult {
        return when (errorCode) {
            BiometricPrompt.ERROR_USER_CANCELED,
            BiometricPrompt.ERROR_NEGATIVE_BUTTON ->
                BiometricResult.CANCELLED_BY_USER

            BiometricPrompt.ERROR_LOCKOUT,
            BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                BiometricResult.LOCKED

            BiometricPrompt.ERROR_NO_BIOMETRICS ->
                BiometricResult.NOT_ENROLLED

            BiometricPrompt.ERROR_HW_NOT_PRESENT,
            BiometricPrompt.ERROR_HW_UNAVAILABLE ->
                BiometricResult.NOT_AVAILABLE

            BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL ->
                BiometricResult.PASSCODE_NOT_SET

            BiometricPrompt.ERROR_CANCELED ->
                BiometricResult.CANCELLED_BY_USER

            else -> BiometricResult.FAILED
        }
    }
}
