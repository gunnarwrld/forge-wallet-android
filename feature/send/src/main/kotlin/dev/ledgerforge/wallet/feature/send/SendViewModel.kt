package dev.ledgerforge.wallet.feature.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.domain.usecase.SendMoney
import dev.ledgerforge.wallet.core.domain.usecase.SendResult
import dev.ledgerforge.wallet.core.money.MoneyParseError
import dev.ledgerforge.wallet.core.money.MoneyParseResult
import dev.ledgerforge.wallet.core.money.MoneyParser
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
    val error: SendError? = null,
    val isSubmitting: Boolean = false,
    val confirmDuplicate: Boolean = false,
)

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

    data object Submit : SendIntent

    /** The user confirmed a second identical send after the duplicate prompt. */
    data object ConfirmDuplicate : SendIntent

    /** The user cancelled the duplicate prompt. Nothing is queued. */
    data object DismissDuplicate : SendIntent
}

sealed interface SendEffect {
    /** The transfer is safely on the device and will go out when it can. */
    data object Queued : SendEffect
}

private data class SendForm(
    val sourceId: AccountId? = null,
    val destinationId: AccountId? = null,
    val amountText: String = "",
    val error: SendError? = null,
    val isSubmitting: Boolean = false,
    val confirmDuplicate: Boolean = false,
)

/**
 * The slice's minimal send flow: edit, then queue. The review step, biometric step-up and the
 * full state machine come with the send feature in week 2.
 */
@HiltViewModel
class SendViewModel
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sendMoney: SendMoney,
    ) : ViewModel() {
        private val form = MutableStateFlow(SendForm())
        private val effectChannel = Channel<SendEffect>(Channel.BUFFERED)

        val effects: Flow<SendEffect> = effectChannel.receiveAsFlow()

        val state: StateFlow<SendUiState> =
            combine(repository.observeWallets(), form, ::toUiState)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SendUiState())

        fun onIntent(intent: SendIntent) {
            when (intent) {
                is SendIntent.SelectSource -> {
                    form.update { it.copy(sourceId = intent.id, error = null, confirmDuplicate = false) }
                }

                is SendIntent.SelectDestination -> {
                    form.update { it.copy(destinationId = intent.id, error = null, confirmDuplicate = false) }
                }

                is SendIntent.EditAmount -> {
                    form.update { it.copy(amountText = intent.text, error = null, confirmDuplicate = false) }
                }

                SendIntent.Submit -> {
                    submit(confirmDuplicate = false)
                }

                SendIntent.ConfirmDuplicate -> {
                    submit(confirmDuplicate = true)
                }

                SendIntent.DismissDuplicate -> {
                    form.update { it.copy(confirmDuplicate = false) }
                }
            }
        }

        private fun submit(confirmDuplicate: Boolean) {
            // Claimed before anything suspends: a second tap would be a second key, and a real
            // second payment. It stays claimed after success, because the screen is leaving.
            if (form.value.isSubmitting) return
            if (form.value.confirmDuplicate && !confirmDuplicate) return
            form.update { it.copy(isSubmitting = true, error = null, confirmDuplicate = false) }
            viewModelScope.launch {
                val current = toUiState(repository.observeWallets().first(), form.value)
                val source = current.source
                val destination = current.destination
                if (source == null || destination == null) {
                    form.update { it.copy(isSubmitting = false) }
                    return@launch
                }
                when (val outcome = queue(source, destination, current.amountText, confirmDuplicate)) {
                    QueueOutcome.Queued -> {
                        effectChannel.send(SendEffect.Queued)
                    }

                    QueueOutcome.PossibleDuplicate -> {
                        form.update { it.copy(isSubmitting = false, confirmDuplicate = true) }
                    }

                    is QueueOutcome.Rejected -> {
                        form.update { it.copy(isSubmitting = false, error = outcome.error) }
                    }
                }
            }
        }

        private suspend fun queue(
            source: Wallet,
            destination: Wallet,
            amountText: String,
            confirmDuplicate: Boolean,
        ): QueueOutcome =
            when (val parsed = MoneyParser.parse(amountText, source.availableBalance.currency)) {
                is MoneyParseResult.Failure -> {
                    QueueOutcome.Rejected(parsed.error.toSendError())
                }

                is MoneyParseResult.Success -> {
                    when (val result = sendMoney(source, destination, parsed.money, confirmDuplicate)) {
                        SendResult.Queued -> QueueOutcome.Queued
                        SendResult.PossibleDuplicate -> QueueOutcome.PossibleDuplicate
                        SendResult.InsufficientFunds -> QueueOutcome.Rejected(SendError.InsufficientFunds)
                        SendResult.AmountNotPositive -> QueueOutcome.Rejected(SendError.AmountNotPositive)
                        SendResult.SameWallet -> QueueOutcome.Rejected(SendError.SameWallet)
                        SendResult.CurrencyMismatch -> QueueOutcome.Rejected(SendError.CurrencyMismatch)
                    }
                }
            }

        private fun toUiState(
            wallets: List<Wallet>,
            form: SendForm,
        ): SendUiState {
            val source = wallets.firstOrNull { it.id == form.sourceId } ?: wallets.firstOrNull()
            val destination = wallets.firstOrNull { it.id == form.destinationId } ?: wallets.firstOrNull { it != source }
            return SendUiState(
                wallets,
                source,
                destination,
                form.amountText,
                form.error,
                form.isSubmitting,
                form.confirmDuplicate,
            )
        }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }

private fun MoneyParseError.toSendError(): SendError =
    when (this) {
        MoneyParseError.Empty -> SendError.AmountEmpty
        MoneyParseError.InvalidCharacter, MoneyParseError.TooManyDecimalSeparators -> SendError.AmountInvalid
        MoneyParseError.TooManyFractionDigits -> SendError.TooManyDecimals
        MoneyParseError.Overflow -> SendError.AmountTooLarge
    }

private sealed interface QueueOutcome {
    data object Queued : QueueOutcome

    data object PossibleDuplicate : QueueOutcome

    data class Rejected(
        val error: SendError,
    ) : QueueOutcome
}
