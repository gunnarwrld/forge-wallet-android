package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.RetryResult
import dev.ledgerforge.wallet.core.testing.FakeSyncRequester
import dev.ledgerforge.wallet.core.testing.FakeWalletRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class RetryTransferTest {
    private val repository = FakeWalletRepository()
    private val sync = FakeSyncRequester()
    private val retryTransfer = RetryTransfer(repository, sync)

    @Test
    fun `a queued retry asks for a sync`() =
        runTest {
            repository.retryResult = RetryResult.Queued

            assertEquals(RetryResult.Queued, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1"), repository.retried)
            assertEquals(1, sync.requests)
            assertEquals(0, sync.immediateRequests)
        }

    @Test
    fun `a retry refused for funds refreshes balances, so the next tap sees money that arrived`() =
        runTest {
            repository.retryResult = RetryResult.InsufficientFunds

            assertEquals(RetryResult.InsufficientFunds, retryTransfer("failed-1"))

            assertEquals(0, sync.requests)
            assertEquals(1, sync.immediateRequests)
        }

    @Test
    fun `nothing to retry syncs nothing`() =
        runTest {
            repository.retryResult = RetryResult.NothingToRetry

            assertEquals(RetryResult.NothingToRetry, retryTransfer("failed-1"))

            assertEquals(0, sync.requests)
            assertEquals(0, sync.immediateRequests)
        }
}
