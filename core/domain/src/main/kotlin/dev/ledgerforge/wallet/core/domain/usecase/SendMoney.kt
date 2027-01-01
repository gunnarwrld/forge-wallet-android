package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.SendLimits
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
    UnknownAccount,
    ExceedsTransferLimit,
    ExceedsDailyLimit,

    /**
     * Local funds check refused, and the refresh that would have confirmed the balance did not
     * finish. Distinct from [InsufficientFunds] so the user is not told the money is missing.
     */
    InsufficientFundsUnrefreshed,
    AmountNotPositive,
    SameWallet,
    CurrencyMismatch,

    /**
     * The same amount to the same person was queued a moment ago. Nothing was queued this time.
     * Confirm with the user, then call again with `confirmDuplicate = true`.
     */
    PossibleDuplicate,
}

/**
 * Validates a send, queues it on the device and asks for a sync. It never touches the network.
 * A local funds refusal refreshes balances once, waits for that refresh, and only then tries the
 * same send again, so a top-up that arrived behind the app can go through without leaving the
 * send flow. If the refresh does not finish, the result is [SendResult.InsufficientFundsUnrefreshed]
 * and the refresh carries on for the next try. The refused attempt inserts nothing, so it does
 * not consume an idempotency key.
 */
class SendMoney
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sync: SyncRequester,
        private val clock: Clock,
        private val limits: SendLimits = SendLimits.EXAMPLE,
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

            val limitRejection = limitRejection(source.id, amount)
            if (limitRejection != null) return limitRejection

            if (!confirmDuplicate && isPossibleDuplicate(source.id, destination.id, amount)) {
                return SendResult.PossibleDuplicate
            }

            val first = attempt(source, destination, amount)
            if (first != SendResult.InsufficientFunds) return first
            if (!sync.refreshBalances()) return SendResult.InsufficientFundsUnrefreshed
            return attempt(source, destination, amount)
        }

        private suspend fun attempt(
            source: Wallet,
            destination: Wallet,
            amount: Money,
        ): SendResult =
            when (repository.queueTransfer(source.id, destination.id, amount)) {
                QueueResult.Queued -> {
                    sync.requestSync()
                    SendResult.Queued
                }

                QueueResult.InsufficientFunds -> {
                    SendResult.InsufficientFunds
                }

                QueueResult.UnknownAccount -> {
                    SendResult.UnknownAccount
                }

                QueueResult.ExceedsTransferLimit -> {
                    SendResult.ExceedsTransferLimit
                }

                QueueResult.ExceedsDailyLimit -> {
                    SendResult.ExceedsDailyLimit
                }
            }

        private suspend fun limitRejection(
            sourceId: AccountId,
            amount: Money,
        ): SendResult? {
            if (amount.minor > limits.perTransferMinor(amount.currency)) return SendResult.ExceedsTransferLimit
            val since = clock.instant().minus(limits.window)
            val already = repository.queuedTotalSince(sourceId, amount.currency, since)
            return if (Math.addExact(already.minor, amount.minor) > limits.rollingWindowMinor(amount.currency)) {
                SendResult.ExceedsDailyLimit
            } else {
                null
            }
        }

        /**
         * True when the same amount to the same person was queued a moment ago. A screen that asks
         * for a step-up (a fingerprint) calls this first, so it can ask about the duplicate before it.
         */
        suspend fun isPossibleDuplicate(
            sourceId: AccountId,
            destinationId: AccountId,
            amount: Money,
        ): Boolean {
            val since = clock.instant().minus(DUPLICATE_WINDOW)
            return repository.findRecentSame(sourceId, destinationId, amount, since)
        }

        companion object {
            /** How far back a matching send still counts as "a moment ago". */
            val DUPLICATE_WINDOW: Duration = Duration.ofMinutes(2)
        }
    }
