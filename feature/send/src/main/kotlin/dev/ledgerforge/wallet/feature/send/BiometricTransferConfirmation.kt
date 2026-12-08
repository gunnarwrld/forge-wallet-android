package dev.ledgerforge.wallet.feature.send

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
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
        override fun attach(activity: FragmentActivity) = host.attach(activity)

        override fun detach(activity: FragmentActivity) = host.detach(activity)

        override suspend fun confirm(): ConfirmationResult {
            val activity = host.activity() ?: return ConfirmationResult.Failed
            return suspendCancellableCoroutine { continuation ->
                val prompt =
                    BiometricPrompt(
                        activity,
                        ContextCompat.getMainExecutor(activity),
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                if (continuation.isActive) continuation.resume(ConfirmationResult.Confirmed)
                            }

                            override fun onAuthenticationError(
                                errorCode: Int,
                                errString: CharSequence,
                            ) {
                                if (!continuation.isActive) return
                                val cancelled =
                                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                                        errorCode == BiometricPrompt.ERROR_CANCELED
                                continuation.resume(
                                    if (cancelled) ConfirmationResult.Cancelled else ConfirmationResult.Failed,
                                )
                            }
                        },
                    )
                continuation.invokeOnCancellation { prompt.cancelAuthentication() }
                prompt.authenticate(transferPromptInfo(activity))
            }
        }
    }

/**
 * API 30 and above can ask for a strong biometric or the device credential together, and must
 * not set a negative button. Older releases can only ask for a weak biometric, with our own cancel.
 */
internal fun transferPromptInfo(context: Context): BiometricPrompt.PromptInfo {
    val builder =
        BiometricPrompt.PromptInfo
            .Builder()
            .setTitle(context.getString(R.string.send_biometric_title))
            .setSubtitle(context.getString(R.string.send_biometric_subtitle))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        builder.setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
    } else {
        builder
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setNegativeButtonText(context.getString(R.string.send_biometric_cancel))
    }
    return builder.build()
}
