package dev.ledgerforge.wallet.core.testing

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.RetryResult
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.money.Money
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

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
     * The next this many [queueTransfer] calls are refused for funds. After that,
     * [nextQueueResult] applies. A one-shot refusal models a stale balance that a refresh fixes.
     */
    var queueFundsRefusals = 0

    /** Holds [queueTransfer] open until completed, to test what happens in the meantime. */
    var queueGate: CompletableDeferred<Unit>? = null

    val retried = mutableListOf<String>()
    val dismissed = mutableListOf<String>()
    var retryResult = RetryResult.Queued

    /**
     * The next this many [retryTransfer] calls are refused for funds. After that,
     * [retryResult] applies.
     */
    var retryFundsRefusals = 0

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
        val result =
            if (queueFundsRefusals > 0) {
                queueFundsRefusals--
                QueueResult.InsufficientFunds
            } else {
                nextQueueResult
            }
        if (result == QueueResult.Queued) queued += QueuedTransfer(source, destination, amount)
        return result
    }

    override suspend fun retryTransfer(failedId: String): RetryResult {
        retried += failedId
        retryGate?.await()
        if (retryFundsRefusals > 0) {
            retryFundsRefusals--
            return RetryResult.InsufficientFunds
        }
        return retryResult
    }

    override suspend fun dismissTransfer(failedId: String) {
        dismissed += failedId
    }

    override suspend fun createDemoWallets(): Boolean {
        demoWalletCalls++
        demoWalletsGate?.await()
        return demoWalletsResult
    }
}

class FakeSyncRequester : SyncRequester {
    var requests = 0
    var immediateRequests = 0

    override suspend fun requestSync() {
        requests++
    }

    override suspend fun syncNow() {
        immediateRequests++
    }
}
