package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.RetryResult
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import javax.inject.Inject

/**
 * Queues a refused transfer again under a new key, then asks for a sync. If the balance last pulled
 * can't cover it, it refreshes that balance instead, so the next tap sees money that has arrived.
 */
class RetryTransfer
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sync: SyncRequester,
    ) {
        suspend operator fun invoke(failedId: String): RetryResult =
            repository.retryTransfer(failedId).also { result ->
                when (result) {
                    RetryResult.Queued -> sync.requestSync()
                    RetryResult.InsufficientFunds -> sync.syncNow()
                    RetryResult.NothingToRetry -> Unit
                }
            }
    }
