package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.RetryResult
import dev.ledgerforge.wallet.core.testing.FakeSyncRequester
import dev.ledgerforge.wallet.core.testing.FakeWalletRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class RetryTransferTest {
    private val repository = FakeWalletRepository()
    private val sync = FakeSyncRequester(repository)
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
            assertEquals(0, sync.refreshes)
        }

    @Test
    fun `a retry over the rolling limit does not refresh balances`() =
        runTest {
            repository.retryResult = RetryResult.ExceedsDailyLimit

            assertEquals(RetryResult.ExceedsDailyLimit, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1"), repository.retried)
            assertEquals(0, sync.refreshes)
        }

    @Test
    fun `a missing source does not refresh balances`() =
        runTest {
            repository.retryResult = RetryResult.UnknownAccount

            assertEquals(RetryResult.UnknownAccount, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1"), repository.retried)
            assertEquals(0, sync.refreshes)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `a funds refusal refreshes once and stays refused when the fresh balance is still short`() =
        runTest {
            repository.retryResult = RetryResult.InsufficientFunds

            assertEquals(RetryResult.InsufficientFunds, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1", "failed-1"), repository.retried)
            assertEquals(1, sync.refreshes)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `a funds refusal waits for the refresh and queues when the fresh balance covers it`() =
        runTest {
            repository.balanceStale = true

            assertEquals(RetryResult.Queued, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1", "failed-1"), repository.retried)
            assertEquals(1, sync.refreshes)
            assertEquals(1, sync.requests)
        }

    @Test
    fun `a funds refusal says the balance could not be refreshed without a second try`() =
        runTest {
            repository.balanceStale = true
            sync.refreshCompletes = false

            assertEquals(RetryResult.InsufficientFundsUnrefreshed, retryTransfer("failed-1"))

            assertEquals(listOf("failed-1"), repository.retried)
            assertEquals(1, sync.refreshes)
            assertEquals(0, sync.requests)
        }
}
