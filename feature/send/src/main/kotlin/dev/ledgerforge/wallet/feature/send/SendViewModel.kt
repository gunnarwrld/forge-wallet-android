package dev.ledgerforge.wallet.feature.send

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.domain.usecase.SendMoney
import dev.ledgerforge.wallet.core.domain.usecase.SendResult
import dev.ledgerforge.wallet.core.money.Money
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SendUiState(
    val wallets: List<Wallet> = emptyList(),
    val source: Wallet? = null,
    val destination: Wallet? = null,
    val amountText: String = "",
    val step: SendStep = SendStep.Edit,
    /** The exact amount to confirm; set only on the review step. */
    val reviewAmount: Money? = null,
    val error: SendError? = null,
    val isConfirming: Boolean = false,
    val isSubmitting: Boolean = false,
    /** The same send went out a moment ago; the review step asks before queueing another. */
    val confirmDuplicate: Boolean = false,
)

enum class SendError {
    AmountEmpty,
    AmountInvalid,
    TooManyDecimals,
    AmountTooLarge,
    AmountNotPositive,
    InsufficientFunds,
    InsufficientFundsUnrefreshed,
    UnknownAccount,
    ExceedsTransferLimit,
    ExceedsDailyLimit,
    SameWallet,
    CurrencyMismatch,

    /** No screen lock on the phone, so the transfer cannot be confirmed. */
    ScreenLockRequired,

    /** The prompt failed or could not be shown. */
    ConfirmationFailed,
}

sealed interface SendIntent {
    data class SelectSource(
        val id: AccountId,
    ) : SendIntent

    data class SelectDestination(
        val id: AccountId,
    ) : SendIntent

    data class EditAmount(
        val text: String,
    ) : SendIntent

    /** Validate the form and show the review step. Nothing is queued yet. */
    data object Review : SendIntent

    /** Leave the review step to change the form. */
    data object BackToEdit : SendIntent

    /** Queue exactly what the review step shows. */
    data object Confirm : SendIntent

    /** The user confirmed a second identical send after the duplicate prompt. */
    data object ConfirmDuplicate : SendIntent

    /** The user cancelled the duplicate prompt. Nothing is queued. */
    data object DismissDuplicate : SendIntent
}

sealed interface SendEffect {
    /** The transfer is safely on the device and will go out when it can. */
    data object Queued : SendEffect
}

/**
 * Send flow: edit, review, biometric step-up, then queue. Every state change goes through
 * [reduce]. This class turns intents into actions and runs the prompt and the queue.
 */
@HiltViewModel
class SendViewModel
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sendMoney: SendMoney,
        private val confirmation: TransferConfirmation,
    ) : ViewModel() {
        private val form = MutableStateFlow(SendForm())
        private val effectChannel = Channel<SendEffect>(Channel.BUFFERED)

        val effects: Flow<SendEffect> = effectChannel.receiveAsFlow()

        val state: StateFlow<SendUiState> =
            combine(repository.observeWallets(), form, ::toUiState)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SendUiState())

        /** The screen owns the activity. The prompt needs it; this class does not keep it. */
        fun attachPrompt(activity: FragmentActivity) = confirmation.attach(activity)

        fun detachPrompt(activity: FragmentActivity) = confirmation.detach(activity)

        fun onIntent(intent: SendIntent) {
            when (intent) {
                is SendIntent.SelectSource -> dispatch(SendAction.SourceSelected(intent.id))
                is SendIntent.SelectDestination -> dispatch(SendAction.DestinationSelected(intent.id))
                is SendIntent.EditAmount -> dispatch(SendAction.AmountEdited(intent.text))
                SendIntent.Review -> review()
                SendIntent.BackToEdit -> dispatch(SendAction.BackToEdit)
                SendIntent.Confirm -> confirm(confirmDuplicate = false)
                SendIntent.ConfirmDuplicate -> confirm(confirmDuplicate = true)
                SendIntent.DismissDuplicate -> dispatch(SendAction.DuplicateDismissed)
            }
        }

        private fun dispatch(action: SendAction) {
            form.update { reduce(it, action) }
        }

        private fun review() {
            viewModelScope.launch {
                val current = toUiState(repository.observeWallets().first(), form.value)
                val source = current.source ?: return@launch
                val destination = current.destination ?: return@launch
                dispatch(reviewAction(source, destination, current.amountText))
            }
        }

        private fun confirm(confirmDuplicate: Boolean) {
            // Claimed before the prompt: a second tap must not open a second prompt or mint a
            // second key. The reducer accepts this only from the review step, so an unchanged
            // form means this tap was not accepted. While the duplicate prompt is up, only its
            // own answer may go on.
            val before = form.value
            if (before.confirmDuplicate != confirmDuplicate) return
            val claimed = reduce(before, SendAction.ConfirmationStarted)
            if (claimed == before || !form.compareAndSet(before, claimed)) return
            val amount = checkNotNull(claimed.reviewAmount)
            val sourceId = claimed.sourceId
            val destinationId = claimed.destinationId
            viewModelScope.launch {
                // Asked before the prompt, so nobody gives a fingerprint and is then told it is a duplicate.
                if (!confirmDuplicate && isPossibleDuplicate(sourceId, destinationId, amount)) {
                    dispatch(SendAction.DuplicateSuspected)
                    return@launch
                }
                when (confirmation.confirm()) {
                    ConfirmationResult.Confirmed -> queue(sourceId, destinationId, amount, confirmDuplicate)
                    ConfirmationResult.Cancelled -> dispatch(SendAction.ConfirmationCancelled)
                    ConfirmationResult.NoScreenLock -> dispatch(SendAction.ConfirmationRefused(SendError.ScreenLockRequired))
                    ConfirmationResult.Failed -> dispatch(SendAction.ConfirmationRefused(SendError.ConfirmationFailed))
                }
            }
        }

        private suspend fun isPossibleDuplicate(
            sourceId: AccountId?,
            destinationId: AccountId?,
            amount: Money,
        ): Boolean = sourceId != null && destinationId != null && sendMoney.isPossibleDuplicate(sourceId, destinationId, amount)

        private suspend fun queue(
            sourceId: AccountId?,
            destinationId: AccountId?,
            amount: Money,
            confirmDuplicate: Boolean,
        ) {
            // Claimed only after the prompt succeeds. Until then nothing is inserted, so a
            // cancel does not consume an idempotency key. It stays claimed after success,
            // because the screen is leaving.
            val before = form.value
            val claimed = reduce(before, SendAction.SubmitStarted)
            if (claimed == before || !form.compareAndSet(before, claimed)) return
            val wallets = repository.observeWallets().first()
            val source = wallets.firstOrNull { it.id == sourceId }
            val destination = wallets.firstOrNull { it.id == destinationId }
            if (source == null || destination == null) {
                // A pinned wallet vanished between review and confirm: send the user back.
                dispatch(SendAction.SubmitFailed(error = null))
                return
            }
            when (val result = sendMoney(source, destination, amount, confirmDuplicate)) {
                SendResult.Queued -> effectChannel.send(SendEffect.Queued)
                SendResult.PossibleDuplicate -> dispatch(SendAction.DuplicateSuspected)
                else -> dispatch(SendAction.SubmitFailed(result.toSendError()))
            }
        }

        private fun toUiState(
            wallets: List<Wallet>,
            form: SendForm,
        ): SendUiState {
            val source = wallets.firstOrNull { it.id == form.sourceId } ?: wallets.firstOrNull()
            val destination = wallets.firstOrNull { it.id == form.destinationId } ?: wallets.firstOrNull { it != source }
            return SendUiState(
                wallets = wallets,
                source = source,
                destination = destination,
                amountText = form.amountText,
                step = form.step,
                reviewAmount = form.reviewAmount,
                error = form.error,
                isConfirming = form.isConfirming,
                isSubmitting = form.isSubmitting,
                confirmDuplicate = form.confirmDuplicate,
            )
        }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }

private fun SendResult.toSendError(): SendError? =
    when (this) {
        SendResult.Queued, SendResult.PossibleDuplicate -> null
        SendResult.InsufficientFunds -> SendError.InsufficientFunds
        SendResult.InsufficientFundsUnrefreshed -> SendError.InsufficientFundsUnrefreshed
        SendResult.UnknownAccount -> SendError.UnknownAccount
        SendResult.ExceedsTransferLimit -> SendError.ExceedsTransferLimit
        SendResult.ExceedsDailyLimit -> SendError.ExceedsDailyLimit
        SendResult.AmountNotPositive -> SendError.AmountNotPositive
        SendResult.SameWallet -> SendError.SameWallet
        SendResult.CurrencyMismatch -> SendError.CurrencyMismatch
    }
