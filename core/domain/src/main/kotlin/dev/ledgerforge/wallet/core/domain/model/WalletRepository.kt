package dev.ledgerforge.wallet.core.domain.model

import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import kotlinx.coroutines.flow.Flow
import java.time.Instant

interface WalletRepository {
    fun observeWallets(): Flow<List<Wallet>>

    fun observeActivity(): Flow<List<ActivityItem>>

    /** Queues a transfer on the device. When this returns [QueueResult.Queued], the intent is durable. */
    suspend fun queueTransfer(
        source: AccountId,
        destination: AccountId,
        amount: Money,
    ): QueueResult

    /**
     * True when a live transfer with the same source, destination, amount and currency was queued
     * at or after [since]. Used to catch a second tap or a resend while the first is still pending.
     */
    suspend fun findRecentSame(
        source: AccountId,
        destination: AccountId,
        amount: Money,
        since: Instant,
    ): Boolean

    /**
     * Sum of live transfers from [walletId] in [currency] queued at or after [since]. Failed and
     * dismissed rows are left out. The enqueue transaction is the gate; this read is for callers
     * that need the total.
     */
    suspend fun queuedTotalSince(
        walletId: AccountId,
        currency: CurrencyCode,
        since: Instant,
    ): Money

    /**
     * Queues a refused transfer again, as a new intent under a new key, and dismisses the refused
     * one. Ledger Forge refused the old key for good: after a 409 it would refuse it forever.
     */
    suspend fun retryTransfer(failedId: String): RetryResult

    /** Hides a refused transfer from the activity list. No money moved, so nothing else changes. */
    suspend fun dismissTransfer(failedId: String)

    /** Creates demo wallets on Ledger Forge. Returns false if they couldn't be created. */
    suspend fun createDemoWallets(): Boolean
}

enum class QueueResult {
    Queued,
    InsufficientFunds,
    UnknownAccount,
    ExceedsTransferLimit,
    ExceedsDailyLimit,
}

enum class RetryResult {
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

    /** It was already retried or dismissed, or it never failed. A double tap lands here. */
    NothingToRetry,
}

interface SyncRequester {
    /** Asks for a sync once the device is online, after any run already in progress. */
    suspend fun requestSync()

    /** Starts over now, cutting any retry backoff short. For when the user asks for fresh data. */
    suspend fun syncNow()

    /**
     * Starts over now, like [syncNow], and waits a short while for that run to finish. True when it
     * finished and the balances on the device are fresh; false when it failed or is still running
     * (offline, or the ledger is slow). The run carries on either way.
     */
    suspend fun refreshBalances(): Boolean
}
