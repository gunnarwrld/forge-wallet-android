package dev.ledgerforge.wallet.core.domain.model

import dev.ledgerforge.wallet.core.money.Money
import java.time.Duration
import java.time.Instant

/** One line of account activity. The amount is signed: debits are negative. */
data class ActivityItem(
    val id: String,
    val accountName: String,
    val amount: Money,
    val at: Instant,
    val status: ActivityStatus,
    val attemptCount: Int = 0,
) {
    /** True when a pending row has failed enough times or is old enough that the user should see it. */
    fun isStuck(now: Instant): Boolean =
        status is ActivityStatus.Pending &&
            (attemptCount >= STUCK_AFTER_ATTEMPTS || !at.plus(STUCK_AFTER).isAfter(now))
}

/** After this many unanswered attempts a pending transfer is shown as stuck. */
const val STUCK_AFTER_ATTEMPTS: Int = 5

/** After this age a pending transfer is shown as stuck, even with fewer attempts. */
val STUCK_AFTER: Duration = Duration.ofHours(24)

sealed interface ActivityStatus {
    /** Queued on this device. Ledger Forge hasn't confirmed it yet. */
    data object Pending : ActivityStatus

    /**
     * Still pending, but the ledger has not confirmed it after several tries or a long wait.
     * The money may already have moved, so this is never shown as failed and cannot be dismissed.
     */
    data object PendingStuck : ActivityStatus

    /** Ledger Forge confirmed it. The statement line hasn't been pulled yet. */
    data object Settled : ActivityStatus

    /** A line on the Ledger Forge statement. */
    data object Posted : ActivityStatus

    /** Ledger Forge refused it, so no money moved. */
    data class Failed(
        val reason: TransferFailure,
    ) : ActivityStatus
}

enum class TransferFailure {
    InsufficientFunds,
    AccountNotFound,
    Rejected,

    /** The key was already used with a different body. The outbox never does that, so it's a client bug. */
    Conflict,
}
