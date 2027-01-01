package dev.ledgerforge.wallet.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.usecase.SendMoney
import dev.ledgerforge.wallet.core.domain.usecase.SendResult
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class SendMoneyRefreshTest {
    private val harness = SyncHarness()
    private val sek = CurrencyCode.of("SEK")
    private val clock = Clock.fixed(Instant.ofEpochSecond(2_000_000_000), ZoneOffset.UTC)

    @After
    fun tearDown() = harness.close()

    @Test
    fun `a send refused on a stale balance queues after the refresh pulls the top-up`() =
        runBlocking {
            val alice = harness.addWallet("alice", 100)
            val bob = harness.addWallet("bob", 0)
            harness.ledger.setBalance("alice", 1_000)
            val sendMoney = SendMoney(harness.repository, HarnessSyncRequester(harness), clock)

            val result = sendMoney(harness.wallet(alice), harness.wallet(bob), Money(400, sek))

            assertEquals(SendResult.Queued, result)
            val posted = harness.ledger.transfers.single()
            assertEquals(400L, posted.amountMinor)
            assertEquals(Money(600, sek), harness.wallet(alice).availableBalance)
        }

    @Test
    fun `a send stays unrefreshed when the pull cannot reach the ledger`() =
        runBlocking {
            val alice = harness.addWallet("alice", 100)
            val bob = harness.addWallet("bob", 0)
            harness.ledger.setBalance("alice", 1_000)
            harness.ledger.readsFail = true
            val sendMoney = SendMoney(harness.repository, HarnessSyncRequester(harness), clock)

            val result = sendMoney(harness.wallet(alice), harness.wallet(bob), Money(400, sek))

            assertEquals(SendResult.InsufficientFundsUnrefreshed, result)
            assertEquals(emptyList(), harness.repository.observeActivity().first())
        }

    private class HarnessSyncRequester(
        private val harness: SyncHarness,
    ) : SyncRequester {
        override suspend fun requestSync() {
            harness.newSynchronizer().sync()
        }

        override suspend fun syncNow() {
            harness.newSynchronizer().sync()
        }

        override suspend fun refreshBalances(): Boolean = harness.newSynchronizer().sync() == SyncResult.Done
    }
}
