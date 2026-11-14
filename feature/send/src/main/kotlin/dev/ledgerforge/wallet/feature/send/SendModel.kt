package dev.ledgerforge.wallet.feature.send

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.StepUpPolicy
import dev.ledgerforge.wallet.core.domain.model.TransferFailure
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.usecase.SendResult
import dev.ledgerforge.wallet.core.money.Money

/** A transfer the user has filled in but not yet sent. */
data class TransferDraft(
    val source: Wallet,
    val destination: Wallet,
    val amount: Money,
) {
    val needsAuthentication: Boolean get() = StepUpPolicy.requiresAuthentication(amount)

    /** What the source wallet can still spend once this goes out. */
    val availableAfter: Money get() = source.availableBalance - amount
}

/** Where the send flow is. Every transition is in [SendReducer]. */
sealed interface SendStep {
    data class Editing(
        val sourceId: AccountId? = null,
        val destinationId: AccountId? = null,
        val amountText: String = "",
        val error: SendError? = null,
    ) : SendStep

    data class Reviewing(
        val draft: TransferDraft,
        val authProblem: AuthProblem? = null,
    ) : SendStep

    /** The fingerprint prompt is up. Nothing is queued until it succeeds. */
    data class AwaitingAuth(
        val draft: TransferDraft,
    ) : SendStep

    /** Being written to the outbox. Brief, but a second tap here must do nothing. */
    data class Queuing(
        val draft: TransferDraft,
    ) : SendStep

    /** On the device and on its way, whether or not there's a network. */
    data class Queued(
        val draft: TransferDraft,
        val id: String,
    ) : SendStep

    data class Settled(
        val draft: TransferDraft,
    ) : SendStep

    data class Failed(
        val draft: TransferDraft,
        val reason: TransferFailure,
    ) : SendStep
}

enum class SendError {
    AmountEmpty,
    AmountInvalid,
    TooManyDecimals,
    AmountTooLarge,
    AmountNotPositive,
    InsufficientFunds,
    SameWallet,
    CurrencyMismatch,
}

enum class AuthProblem {
    Failed,
    Unavailable,
}

enum class AuthResult {
    Succeeded,
    Cancelled,
    Failed,
    Unavailable,
}

data class SendModel(
    val wallets: List<Wallet> = emptyList(),
    val step: SendStep = SendStep.Editing(),
) {
    /** On the form: the chosen source wallet, or the first one. */
    val source: Wallet?
        get() {
            val form = step as? SendStep.Editing ?: return null
            return wallets.firstOrNull { it.id == form.sourceId } ?: wallets.firstOrNull()
        }

    /** On the form: the chosen destination, or the first wallet that isn't the source. */
    val destination: Wallet?
        get() {
            val form = step as? SendStep.Editing ?: return null
            val sourceId = source?.id
            return wallets.firstOrNull { it.id == form.destinationId } ?: wallets.firstOrNull { it.id != sourceId }
        }
}

sealed interface SendEvent {
    data class WalletsChanged(
        val wallets: List<Wallet>,
    ) : SendEvent

    data class SelectSource(
        val id: AccountId,
    ) : SendEvent

    data class SelectDestination(
        val id: AccountId,
    ) : SendEvent

    data class EditAmount(
        val text: String,
    ) : SendEvent

    data object Continue : SendEvent

    data object Edit : SendEvent

    data object Confirm : SendEvent

    data class AuthFinished(
        val result: AuthResult,
    ) : SendEvent

    data class QueueFinished(
        val result: SendResult,
    ) : SendEvent

    data class StatusChanged(
        val status: ActivityStatus?,
    ) : SendEvent
}

/** Work the reducer asks for. It never does any itself, which is what keeps it testable. */
sealed interface SendEffect {
    data class Authenticate(
        val draft: TransferDraft,
    ) : SendEffect

    data class Queue(
        val draft: TransferDraft,
    ) : SendEffect

    data class Observe(
        val id: String,
    ) : SendEffect

    /** The balances may be stale: money can arrive behind the app's back. */
    data object RefreshBalances : SendEffect
}

data class Next(
    val model: SendModel,
    val effect: SendEffect? = null,
)
