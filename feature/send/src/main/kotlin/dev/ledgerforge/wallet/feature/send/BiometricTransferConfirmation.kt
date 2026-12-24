package dev.ledgerforge.wallet.feature.send

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * The activity that can show [BiometricPrompt]. The screen binds it; the prompt reads it.
 * A weak reference so a destroyed activity is not kept alive by this singleton.
 */
@Singleton
class BiometricPromptHost
    @Inject
    constructor() {
        private var activityRef: WeakReference<FragmentActivity>? = null

        fun attach(activity: FragmentActivity) {
            activityRef = WeakReference(activity)
        }

        fun detach(activity: FragmentActivity) {
            if (activityRef?.get() === activity) activityRef = null
        }

        fun activity(): FragmentActivity? = activityRef?.get()
    }

/** Shows the system biometric or device-credential prompt. androidx.biometric 1.1.0. */
class BiometricTransferConfirmation
    @Inject
    constructor(
        private val host: BiometricPromptHost,
    ) : TransferConfirmation {
        private val active = ActiveConfirmation<BiometricPrompt.AuthenticationCallback, ConfirmationResult>()

        /** The waiting confirmation's prompt on the newest activity, so a cancel reaches it. */
        private var prompt: BiometricPrompt? = null

        override fun attach(activity: FragmentActivity) {
            host.attach(activity)
            // androidx.biometric asks for the prompt to be built again on each new activity while it
            // is shown, so a confirmation that waits across a rotation keeps its callback.
            val waiting = active.callback() ?: return
            prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), waiting)
        }

        override fun detach(activity: FragmentActivity) = host.detach(activity)

        override suspend fun confirm(): ConfirmationResult {
            // Without an activity there is nothing to show the prompt on. Failed, so the user is told.
            val activity = host.activity() ?: return ConfirmationResult.Failed
            val authenticators = transferAuthenticators(Build.VERSION.SDK_INT)
            val deviceSecure = activity.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
            when (screenLockStatus(deviceSecure, BiometricManager.from(activity).canAuthenticate(authenticators))) {
                ScreenLockStatus.Ready -> Unit
                ScreenLockStatus.NoScreenLock -> return ConfirmationResult.NoScreenLock
                ScreenLockStatus.Unavailable -> return ConfirmationResult.Failed
            }
            return suspendCancellableCoroutine { continuation ->
                // Only an answer from the prompt ends the wait; a second or late one is dropped.
                val callback =
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            active.answer(this, ConfirmationResult.Confirmed)
                        }

                        override fun onAuthenticationError(
                            errorCode: Int,
                            errString: CharSequence,
                        ) {
                            active.answer(this, promptErrorResult(errorCode))
                        }
                    }
                active.start(callback) { result ->
                    prompt = null
                    if (continuation.isActive) continuation.resume(result)
                }
                continuation.invokeOnCancellation {
                    active.clear(callback)
                    prompt?.cancelAuthentication()
                    prompt = null
                }
                val shown = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
                prompt = shown
                shown.authenticate(transferPromptInfo(activity, authenticators))
            }
        }
    }

/**
 * What a transfer may be confirmed with: a biometric or the screen lock (PIN, pattern or password).
 * API 30 and above take a strong biometric. Below 30, androidx.biometric 1.1.0 cannot combine a
 * strong biometric with the screen lock, but it can combine a weak one, so a phone that has only a
 * PIN can still send.
 */
internal fun transferAuthenticators(sdkInt: Int): Int =
    if (sdkInt >= Build.VERSION_CODES.R) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL

internal enum class ScreenLockStatus {
    Ready,
    NoScreenLock,
    Unavailable,
}

/**
 * Whether the prompt can be shown. The screen lock is always an allowed authenticator, so a
 * secure phone can confirm; a phone without a screen lock cannot, and is told to set one up.
 */
internal fun screenLockStatus(
    deviceSecure: Boolean,
    canAuthenticate: Int,
): ScreenLockStatus =
    when {
        !deviceSecure -> ScreenLockStatus.NoScreenLock
        canAuthenticate == BiometricManager.BIOMETRIC_SUCCESS -> ScreenLockStatus.Ready
        canAuthenticate == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> ScreenLockStatus.NoScreenLock
        else -> ScreenLockStatus.Unavailable
    }

private fun promptErrorResult(errorCode: Int): ConfirmationResult =
    when (errorCode) {
        BiometricPrompt.ERROR_USER_CANCELED,
        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
        BiometricPrompt.ERROR_CANCELED,
        -> ConfirmationResult.Cancelled

        // The screen lock was removed while the review was open.
        BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
        BiometricPrompt.ERROR_NO_BIOMETRICS,
        -> ConfirmationResult.NoScreenLock

        else -> ConfirmationResult.Failed
    }

/** The screen lock is allowed, so the system shows its own cancel and no negative button is set. */
internal fun transferPromptInfo(
    context: Context,
    authenticators: Int,
): BiometricPrompt.PromptInfo =
    BiometricPrompt.PromptInfo
        .Builder()
        .setTitle(context.getString(R.string.send_biometric_title))
        .setSubtitle(context.getString(R.string.send_biometric_subtitle))
        .setAllowedAuthenticators(authenticators)
        .build()
