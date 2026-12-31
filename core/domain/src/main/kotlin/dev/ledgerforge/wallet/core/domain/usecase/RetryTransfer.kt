package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.RetryResult
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import javax.inject.Inject

/**
 * Queues a refused transfer again under a new key, then asks for a sync.
 * A local funds refusal refreshes balances once, waits for that refresh, and only then tries
 * again. If the refresh does not finish, the result is [RetryResult.InsufficientFundsUnrefreshed].
 * The refused attempt leaves the failed row in place and inserts nothing, so the next call
 * checks funds again and does not reuse the refused key.
 */
class RetryTransfer
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sync: SyncRequester,
    ) {
        suspend operator fun invoke(failedId: String): RetryResult {
            val first = repository.retryTransfer(failedId)
            if (first != RetryResult.InsufficientFunds) {
                if (first == RetryResult.Queued) sync.requestSync()
                return first
            }
            if (!sync.refreshBalances()) return RetryResult.InsufficientFundsUnrefreshed
            return repository.retryTransfer(failedId).also { result ->
                if (result == RetryResult.Queued) sync.requestSync()
            }
        }
    }
