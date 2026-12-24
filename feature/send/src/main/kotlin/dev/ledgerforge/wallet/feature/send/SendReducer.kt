package dev.ledgerforge.wallet.feature.send

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.Money
import dev.ledgerforge.wallet.core.money.MoneyParseError
import dev.ledgerforge.wallet.core.money.MoneyParseResult
import dev.ledgerforge.wallet.core.money.MoneyParser

/** Where the user is in the send flow. */
enum class SendStep {
    /** Picking wallets and typing the amount. */
    Edit,

    /** Reading back exactly what will be sent before confirming it. */
    Review,
}

/** The send flow's own state, before it is joined with the wallets the repository emits. */
internal data class SendForm(
    val sourceId: AccountId? = null,
    val destinationId: AccountId? = null,
    val amountText: String = "",
    val step: SendStep = SendStep.Edit,
    /** The exact amount shown on the review step; only set while [step] is [SendStep.Review]. */
    val reviewAmount: Money? = null,
    val error: SendError? = null,
    /** The biometric prompt is up. A second confirm is ignored until it finishes. */
    val isConfirming: Boolean = false,
    val isSubmitting: Boolean = false,
    /** The duplicate prompt is up on the review step. Nothing was queued. */
    val confirmDuplicate: Boolean = false,
)

/** Everything that can change a [SendForm]: user intents after validation, and queue outcomes. */
internal sealed interface SendAction {
    data class SourceSelected(
        val id: AccountId,
    ) : SendAction

    data class DestinationSelected(
        val id: AccountId,
    ) : SendAction

    data class AmountEdited(
        val text: String,
    ) : SendAction

    /** The form was valid; pins the wallets so the review shows what will really be sent. */
    data class ReviewOpened(
        val sourceId: AccountId,
        val destinationId: AccountId,
        val amount: Money,
    ) : SendAction

    data class ReviewRefused(
        val error: SendError,
    ) : SendAction

    data object BackToEdit : SendAction

    /** The review was accepted and the biometric prompt is starting. Nothing is queued yet. */
    data object ConfirmationStarted : SendAction

    /** The user cancelled the prompt. Stay on the review; the key was never created. */
    data object ConfirmationCancelled : SendAction

    /** The phone could not confirm it is the owner. Stay on the review and say why; nothing was queued. */
    data class ConfirmationRefused(
        val error: SendError,
    ) : SendAction

    data object SubmitStarted : SendAction

    /** Queueing was refused; [error] is null when there is nothing the user can fix. */
    data class SubmitFailed(
        val error: SendError?,
    ) : SendAction

    /** The same send was queued a moment ago, so nothing was queued. Stay on the review and ask. */
    data object DuplicateSuspected : SendAction

    /** The user cancelled the duplicate prompt. Stay on the review. */
    data object DuplicateDismissed : SendAction
}

/**
 * The send flow's state machine. Pure, so every transition is unit-testable without coroutines.
 * An action that is not allowed in the current state returns the state unchanged; the view model
 * relies on that to tell whether a submit was accepted.
 */
internal fun reduce(
    form: SendForm,
    action: SendAction,
): SendForm {
    // Once a transfer is being queued nothing may change it: the screen is about to leave.
    if (form.isSubmitting) {
        return when (action) {
            is SendAction.SubmitFailed -> {
                form.copy(
                    isSubmitting = false,
                    isConfirming = false,
                    step = SendStep.Edit,
                    reviewAmount = null,
                    error = action.error,
                )
            }

            SendAction.DuplicateSuspected -> {
                form.copy(isSubmitting = false, confirmDuplicate = true)
            }

            else -> {
                form
            }
        }
    }
    if (form.isConfirming) return reduceWhileConfirming(form, action)
    return when (action) {
        is SendAction.SourceSelected -> {
            form.editing { copy(sourceId = action.id, error = null) }
        }

        is SendAction.DestinationSelected -> {
            form.editing { copy(destinationId = action.id, error = null) }
        }

        is SendAction.AmountEdited -> {
            form.editing { copy(amountText = action.text, error = null) }
        }

        is SendAction.ReviewOpened -> {
            form.editing {
                copy(
                    sourceId = action.sourceId,
                    destinationId = action.destinationId,
                    step = SendStep.Review,
                    reviewAmount = action.amount,
                    error = null,
                )
            }
        }

        is SendAction.ReviewRefused -> {
            form.editing { copy(error = action.error) }
        }

        SendAction.BackToEdit -> {
            if (form.step == SendStep.Review) {
                form.copy(step = SendStep.Edit, reviewAmount = null, confirmDuplicate = false)
            } else {
                form
            }
        }

        SendAction.ConfirmationStarted -> {
            if (form.step == SendStep.Review && form.reviewAmount != null) {
                form.copy(isConfirming = true, confirmDuplicate = false, error = null)
            } else {
                form
            }
        }

        SendAction.DuplicateDismissed -> {
            form.copy(confirmDuplicate = false)
        }

        SendAction.ConfirmationCancelled,
        is SendAction.ConfirmationRefused,
        SendAction.SubmitStarted,
        is SendAction.SubmitFailed,
        SendAction.DuplicateSuspected,
        -> {
            form
        }
    }
}

/** The prompt is the double-tap claim. Only its result may move the form on. */
private fun reduceWhileConfirming(
    form: SendForm,
    action: SendAction,
): SendForm =
    when (action) {
        SendAction.ConfirmationCancelled -> {
            form.copy(isConfirming = false)
        }

        is SendAction.ConfirmationRefused -> {
            form.copy(isConfirming = false, error = action.error)
        }

        SendAction.SubmitStarted -> {
            if (form.reviewAmount != null) form.copy(isConfirming = false, isSubmitting = true) else form
        }

        SendAction.DuplicateSuspected -> {
            form.copy(isConfirming = false, confirmDuplicate = true)
        }

        else -> {
            form
        }
    }

private inline fun SendForm.editing(change: SendForm.() -> SendForm): SendForm = if (step == SendStep.Edit) change() else this

/**
 * Checks what can be checked before the review step. Funds are left to the queue, which is the
 * only place that knows about transfers still waiting to go out.
 */
internal fun reviewAction(
    source: Wallet,
    destination: Wallet,
    amountText: String,
): SendAction =
    when (val parsed = MoneyParser.parse(amountText, source.availableBalance.currency)) {
        is MoneyParseResult.Failure -> {
            SendAction.ReviewRefused(parsed.error.toSendError())
        }

        is MoneyParseResult.Success -> {
            when {
                !parsed.money.isPositive -> {
                    SendAction.ReviewRefused(SendError.AmountNotPositive)
                }

                source.id == destination.id -> {
                    SendAction.ReviewRefused(SendError.SameWallet)
                }

                parsed.money.currency != destination.availableBalance.currency -> {
                    SendAction.ReviewRefused(SendError.CurrencyMismatch)
                }

                else -> {
                    SendAction.ReviewOpened(source.id, destination.id, parsed.money)
                }
            }
        }
    }

private fun MoneyParseError.toSendError(): SendError =
    when (this) {
        MoneyParseError.Empty -> SendError.AmountEmpty
        MoneyParseError.InvalidCharacter, MoneyParseError.TooManyDecimalSeparators -> SendError.AmountInvalid
        MoneyParseError.TooManyFractionDigits -> SendError.TooManyDecimals
        MoneyParseError.Overflow -> SendError.AmountTooLarge
    }
