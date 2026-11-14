package dev.ledgerforge.wallet.feature.send

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * The system fingerprint prompt as a suspend call. Only BIOMETRIC_STRONG counts: a weak face
 * unlock that a photo can fool shouldn't be able to move money.
 */
internal class BiometricAuthenticator(
    private val activity: FragmentActivity,
) {
    suspend fun authenticate(
        title: String,
        subtitle: String,
        cancel: String,
    ): AuthResult {
        val available = BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        if (!available) return AuthResult.Unavailable
        return suspendCancellableCoroutine { continuation ->
            val callback =
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        continuation.resumeIfActive(AuthResult.Succeeded)
                    }

                    override fun onAuthenticationError(
                        errorCode: Int,
                        errString: CharSequence,
                    ) {
                        continuation.resumeIfActive(if (errorCode in DISMISSED) AuthResult.Cancelled else AuthResult.Failed)
                    }

                    // onAuthenticationFailed is a finger that didn't match. The prompt stays up for another try.
                }
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            val info =
                BiometricPrompt.PromptInfo
                    .Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setNegativeButtonText(cancel)
                    .setAllowedAuthenticators(BIOMETRIC_STRONG)
                    .build()
            prompt.authenticate(info)
            continuation.invokeOnCancellation { prompt.cancelAuthentication() }
        }
    }

    private companion object {
        val DISMISSED =
            setOf(
                BiometricPrompt.ERROR_USER_CANCELED,
                BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                BiometricPrompt.ERROR_CANCELED,
            )
    }
}

private fun <T> CancellableContinuation<T>.resumeIfActive(value: T) {
    if (isActive) resume(value)
}

@Composable
internal fun rememberBiometricAuthenticator(): BiometricAuthenticator {
    val context = LocalContext.current
    return remember(context) { BiometricAuthenticator(context.findFragmentActivity()) }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity =
    when (this) {
        is FragmentActivity -> this
        is ContextWrapper -> baseContext.findFragmentActivity()
        else -> error("The send screen has to run in a FragmentActivity to show the fingerprint prompt")
    }
