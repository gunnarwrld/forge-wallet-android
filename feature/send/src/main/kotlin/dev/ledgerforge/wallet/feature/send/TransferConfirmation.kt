package dev.ledgerforge.wallet.feature.send

import androidx.fragment.app.FragmentActivity

/** What the biometric (or device-credential) prompt decided. */
enum class ConfirmationResult {
    Confirmed,
    Cancelled,
    Failed,
}

/**
 * Step-up before a reviewed transfer is queued. The screen attaches the activity; the view
 * model only asks for a decision.
 */
interface TransferConfirmation {
    fun attach(activity: FragmentActivity) = Unit

    fun detach(activity: FragmentActivity) = Unit

    suspend fun confirm(): ConfirmationResult
}
