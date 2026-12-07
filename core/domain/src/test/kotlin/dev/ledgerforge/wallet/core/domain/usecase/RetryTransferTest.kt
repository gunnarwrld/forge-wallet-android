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
        }

    @Test
    fun `nothing left to retry does not sync`() =
        runTest {
            repository.retryResult = RetryResult.NothingToRetry

            assertEquals(RetryResult.NothingToRetry, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1"), repository.retried)
            assertEquals(0, sync.requests)
            assertEquals(0, sync.immediateRequests)
        }

    @Test
    fun `a funds refusal refreshes once and stays refused when still short`() =
        runTest {
            repository.retryResult = RetryResult.InsufficientFunds

            assertEquals(RetryResult.InsufficientFunds, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1", "failed-1"), repository.retried)
            assertEquals(1, sync.immediateRequests)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `a funds refusal refreshes and queues when the balance then covers it`() =
        runTest {
            repository.retryFundsRefusals = 1

            assertEquals(RetryResult.Queued, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1", "failed-1"), repository.retried)
            assertEquals(1, sync.immediateRequests)
            assertEquals(1, sync.requests)
        }
}
