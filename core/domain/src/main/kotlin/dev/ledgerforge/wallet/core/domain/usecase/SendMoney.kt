package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.money.Money
import java.time.Clock
import java.time.Duration
import javax.inject.Inject

enum class SendResult {
    Queued,
    InsufficientFunds,
    AmountNotPositive,
    SameWallet,
    CurrencyMismatch,

    /**
     * The same amount to the same person was queued a moment ago. Nothing was queued this time.
     * Confirm with the user, then call again with `confirmDuplicate = true`.
     */
    PossibleDuplicate,
}

/** Validates a send, queues it on the device and asks for a sync. It never touches the network. */
class SendMoney
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sync: SyncRequester,
        private val clock: Clock,
    ) {
        suspend operator fun invoke(
            source: Wallet,
            destination: Wallet,
            amount: Money,
            confirmDuplicate: Boolean = false,
        ): SendResult {
            val rejection =
                when {
                    !amount.isPositive -> SendResult.AmountNotPositive
                    source.id == destination.id -> SendResult.SameWallet
                    amount.currency != source.postedBalance.currency -> SendResult.CurrencyMismatch
                    amount.currency != destination.postedBalance.currency -> SendResult.CurrencyMismatch
                    else -> null
                }
            if (rejection != null) return rejection

            if (!confirmDuplicate && isRecentDuplicate(source, destination, amount)) {
                return SendResult.PossibleDuplicate
            }

            return when (repository.queueTransfer(source.id, destination.id, amount)) {
                QueueResult.Queued -> {
                    sync.requestSync()
                    SendResult.Queued
                }

                QueueResult.InsufficientFunds -> {
                    SendResult.InsufficientFunds
                }
            }
        }

        private suspend fun isRecentDuplicate(
            source: Wallet,
            destination: Wallet,
            amount: Money,
        ): Boolean {
            val since = clock.instant().minus(DUPLICATE_WINDOW)
            return repository.findRecentSame(source.id, destination.id, amount, since)
        }

        companion object {
            /** How far back a matching send still counts as "a moment ago". */
            val DUPLICATE_WINDOW: Duration = Duration.ofMinutes(2)
        }
    }
