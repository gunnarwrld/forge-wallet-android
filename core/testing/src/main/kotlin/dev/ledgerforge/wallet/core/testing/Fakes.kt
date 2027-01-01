package dev.ledgerforge.wallet.core.testing

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.RetryResult
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant

data class QueuedTransfer(
    val source: AccountId,
    val destination: AccountId,
    val amount: Money,
)

class FakeWalletRepository : WalletRepository {
    val wallets = MutableStateFlow<List<Wallet>>(emptyList())
    val activity = MutableStateFlow<List<ActivityItem>>(emptyList())
    val queued = mutableListOf<QueuedTransfer>()
    var nextQueueResult = QueueResult.Queued

    /**
     * Epoch millis stamped onto queued transfers for [findRecentSame]. Null uses the wall clock,
     * which is enough when the caller also uses a real [java.time.Clock].
     */
    var nowEpochMs: Long? = null

    private val queuedAt = mutableListOf<QueuedAt>()

    /**
     * True while the device's balance is behind the ledger (a top-up arrived behind the app):
     * [queueTransfer] and [retryTransfer] are refused for funds. Only a refresh that
     * [FakeSyncRequester.refreshBalances] completes clears it; [FakeSyncRequester.syncNow] only
     * schedules a run, as on a device, so a caller that does not await the refresh stays refused.
     */
    var balanceStale = false

    /** Holds [queueTransfer] open until completed, to test what happens in the meantime. */
    var queueGate: CompletableDeferred<Unit>? = null

    val retried = mutableListOf<String>()
    val dismissed = mutableListOf<String>()
    var retryResult = RetryResult.Queued

    /** Holds [retryTransfer] open until completed, to test what happens in the meantime. */
    var retryGate: CompletableDeferred<Unit>? = null

    var demoWalletsResult = true
    var demoWalletCalls = 0

    /** Holds [createDemoWallets] open until completed, to test what happens in the meantime. */
    var demoWalletsGate: CompletableDeferred<Unit>? = null

    override fun observeWallets(): Flow<List<Wallet>> = wallets

    override fun observeActivity(): Flow<List<ActivityItem>> = activity

    override suspend fun queueTransfer(
        source: AccountId,
        destination: AccountId,
        amount: Money,
    ): QueueResult {
        queueGate?.await()
        val result = if (balanceStale) QueueResult.InsufficientFunds else nextQueueResult
        if (result == QueueResult.Queued) {
            queued += QueuedTransfer(source, destination, amount)
            queuedAt += QueuedAt(source, destination, amount, currentTimeMillis())
        }
        return result
    }

    override suspend fun findRecentSame(
        source: AccountId,
        destination: AccountId,
        amount: Money,
        since: Instant,
    ): Boolean {
        val sinceMs = since.toEpochMilli()
        return queuedAt.any {
            it.source == source &&
                it.destination == destination &&
                it.amount == amount &&
                it.atEpochMs >= sinceMs
        }
    }

    override suspend fun queuedTotalSince(
        walletId: AccountId,
        currency: CurrencyCode,
        since: Instant,
    ): Money {
        val sinceMs = since.toEpochMilli()
        val total =
            queuedAt
                .filter { it.source == walletId && it.amount.currency == currency && it.atEpochMs >= sinceMs }
                .sumOf { it.amount.minor }
        return Money(total, currency)
    }

    private fun currentTimeMillis(): Long = nowEpochMs ?: System.currentTimeMillis()

    override suspend fun retryTransfer(failedId: String): RetryResult {
        retried += failedId
        retryGate?.await()
        return if (balanceStale) RetryResult.InsufficientFunds else retryResult
    }

    override suspend fun dismissTransfer(failedId: String) {
        dismissed += failedId
    }

    override suspend fun createDemoWallets(): Boolean {
        demoWalletCalls++
        demoWalletsGate?.await()
        return demoWalletsResult
    }

    private data class QueuedAt(
        val source: AccountId,
        val destination: AccountId,
        val amount: Money,
        val atEpochMs: Long,
    )
}

/** Pass the [repository] whose stale balance a completed [refreshBalances] should clear. */
class FakeSyncRequester(
    private val repository: FakeWalletRepository? = null,
) : SyncRequester {
    var requests = 0
    var immediateRequests = 0
    var refreshes = 0

    /** False models a refresh that does not finish in time: offline, or the ledger is slow. */
    var refreshCompletes = true

    override suspend fun requestSync() {
        requests++
    }

    override suspend fun syncNow() {
        immediateRequests++
    }

    override suspend fun refreshBalances(): Boolean {
        refreshes++
        if (!refreshCompletes) return false
        repository?.balanceStale = false
        return true
    }
}
