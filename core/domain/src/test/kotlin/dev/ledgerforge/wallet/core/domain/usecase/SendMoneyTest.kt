package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.TransferProblem
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import dev.ledgerforge.wallet.core.testing.FakeSyncRequester
import dev.ledgerforge.wallet.core.testing.FakeWalletRepository
import dev.ledgerforge.wallet.core.testing.QueuedTransfer
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class SendMoneyTest {
    private val sek = CurrencyCode.of("SEK")
    private val eur = CurrencyCode.of("EUR")
    private val alice = wallet("alice", sek)
    private val bob = wallet("bob", sek)

    private val repository = FakeWalletRepository()
    private val sync = FakeSyncRequester()
    private val sendMoney = SendMoney(repository, sync)

    @Test
    fun `queues the transfer, returns its id and asks for a sync`() =
        runTest {
            val result = sendMoney(alice, bob, Money(1_250, sek))

            assertEquals(SendResult.Queued("transfer-1"), result)
            assertEquals(listOf(QueuedTransfer(alice.id, bob.id, Money(1_250, sek))), repository.queued)
            assertEquals(1, sync.requests)
            assertEquals(0, sync.immediateRequests)
        }

    @Test
    fun `refuses zero and negative amounts without queueing`() =
        runTest {
            assertEquals(SendResult.Refused(TransferProblem.AmountNotPositive), sendMoney(alice, bob, Money(0, sek)))
            assertEquals(SendResult.Refused(TransferProblem.AmountNotPositive), sendMoney(alice, bob, Money(-1, sek)))
            assertEquals(emptyList(), repository.queued)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `refuses sending to the same wallet`() =
        runTest {
            assertEquals(SendResult.Refused(TransferProblem.SameWallet), sendMoney(alice, alice, Money(100, sek)))
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `refuses a currency that does not match both wallets`() =
        runTest {
            val euroWallet = wallet("euro", eur)

            assertEquals(SendResult.Refused(TransferProblem.CurrencyMismatch), sendMoney(alice, bob, Money(100, eur)))
            assertEquals(SendResult.Refused(TransferProblem.CurrencyMismatch), sendMoney(alice, euroWallet, Money(100, sek)))
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `refuses more than the available balance before queueing, and refreshes that balance`() =
        runTest {
            assertEquals(SendResult.Refused(TransferProblem.InsufficientFunds), sendMoney(alice, bob, Money(10_001, sek)))
            assertEquals(emptyList(), repository.queued)
            // The balance is the last one pulled, and money may have arrived since. The next try sees it.
            assertEquals(1, sync.immediateRequests)
        }

    @Test
    fun `insufficient funds from the queue refreshes balances instead of syncing a transfer`() =
        runTest {
            repository.nextQueueResult = QueueResult.InsufficientFunds

            assertEquals(SendResult.Refused(TransferProblem.InsufficientFunds), sendMoney(alice, bob, Money(100, sek)))
            assertEquals(0, sync.requests)
            assertEquals(1, sync.immediateRequests)
        }

    @Test
    fun `refusals a fresh balance can't change don't refresh`() =
        runTest {
            sendMoney(alice, bob, Money(0, sek))
            sendMoney(alice, alice, Money(100, sek))
            sendMoney(alice, bob, Money(100, eur))

            assertEquals(0, sync.immediateRequests)
        }

    private fun wallet(
        id: String,
        currency: CurrencyCode,
    ) = Wallet(AccountId(id), id, Money(10_000, currency), Money(10_000, currency))
}
