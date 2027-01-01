package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import dev.ledgerforge.wallet.core.testing.FakeSyncRequester
import dev.ledgerforge.wallet.core.testing.FakeWalletRepository
import dev.ledgerforge.wallet.core.testing.QueuedTransfer
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals

class SendMoneyTest {
    private val sek = CurrencyCode.of("SEK")
    private val eur = CurrencyCode.of("EUR")
    private val alice = wallet("alice", sek)
    private val bob = wallet("bob", sek)
    private val carol = wallet("carol", sek)

    private val repository = FakeWalletRepository()
    private val sync = FakeSyncRequester(repository)
    private var now = Instant.parse("2026-12-22T12:00:00Z")
    private val clock =
        object : Clock() {
            override fun instant(): Instant = now

            override fun getZone() = ZoneOffset.UTC

            override fun withZone(zone: ZoneId) = this
        }
    private val sendMoney = SendMoney(repository, sync, clock)

    @Before
    fun setUp() {
        repository.nowEpochMs = now.toEpochMilli()
    }

    @Test
    fun `queues the transfer and asks for a sync`() =
        runTest {
            val result = sendMoney(alice, bob, Money(1_250, sek))

            assertEquals(SendResult.Queued, result)
            assertEquals(listOf(QueuedTransfer(alice.id, bob.id, Money(1_250, sek))), repository.queued)
            assertEquals(1, sync.requests)
        }

    @Test
    fun `refuses zero and negative amounts without queueing`() =
        runTest {
            assertEquals(SendResult.AmountNotPositive, sendMoney(alice, bob, Money(0, sek)))
            assertEquals(SendResult.AmountNotPositive, sendMoney(alice, bob, Money(-1, sek)))
            assertEquals(emptyList(), repository.queued)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `refuses sending to the same wallet`() =
        runTest {
            assertEquals(SendResult.SameWallet, sendMoney(alice, alice, Money(100, sek)))
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `refuses a currency that does not match both wallets`() =
        runTest {
            val euroWallet = wallet("euro", eur)

            assertEquals(SendResult.CurrencyMismatch, sendMoney(alice, bob, Money(100, eur)))
            assertEquals(SendResult.CurrencyMismatch, sendMoney(alice, euroWallet, Money(100, sek)))
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `the duplicate check alone queues nothing and matches what a send would report`() =
        runTest {
            assertEquals(false, sendMoney.isPossibleDuplicate(alice.id, bob.id, Money(1_250, sek)))
            sendMoney(alice, bob, Money(1_250, sek))

            assertEquals(true, sendMoney.isPossibleDuplicate(alice.id, bob.id, Money(1_250, sek)))
            assertEquals(false, sendMoney.isPossibleDuplicate(alice.id, carol.id, Money(1_250, sek)))
            assertEquals(1, repository.queued.size)
        }

    @Test
    fun `a missing source does not refresh balances`() =
        runTest {
            repository.nextQueueResult = QueueResult.UnknownAccount

            assertEquals(SendResult.UnknownAccount, sendMoney(alice, bob, Money(100, sek)))

            assertEquals(emptyList(), repository.queued)
            assertEquals(0, sync.refreshes)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `a funds refusal refreshes once and stays refused when the fresh balance is still short`() =
        runTest {
            repository.nextQueueResult = QueueResult.InsufficientFunds

            assertEquals(SendResult.InsufficientFunds, sendMoney(alice, bob, Money(100, sek)))

            assertEquals(emptyList(), repository.queued)
            assertEquals(1, sync.refreshes)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `a funds refusal says the balance could not be refreshed when the refresh does not finish`() =
        runTest {
            repository.balanceStale = true
            sync.refreshCompletes = false

            assertEquals(SendResult.InsufficientFundsUnrefreshed, sendMoney(alice, bob, Money(100, sek)))

            assertEquals(emptyList(), repository.queued)
            assertEquals(1, sync.refreshes)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `a possible duplicate is reported before any funds refresh`() =
        runTest {
            sendMoney(alice, bob, Money(1_250, sek))
            repository.balanceStale = true

            assertEquals(SendResult.PossibleDuplicate, sendMoney(alice, bob, Money(1_250, sek)))
            assertEquals(0, sync.refreshes)
        }

    @Test
    fun `a second identical send within two minutes is a possible duplicate`() =
        runTest {
            assertEquals(SendResult.Queued, sendMoney(alice, bob, Money(1_250, sek)))

            assertEquals(SendResult.PossibleDuplicate, sendMoney(alice, bob, Money(1_250, sek)))
            assertEquals(listOf(QueuedTransfer(alice.id, bob.id, Money(1_250, sek))), repository.queued)
            assertEquals(1, sync.requests)
        }

    @Test
    fun `confirming a possible duplicate queues exactly one more transfer`() =
        runTest {
            sendMoney(alice, bob, Money(1_250, sek))

            assertEquals(SendResult.Queued, sendMoney(alice, bob, Money(1_250, sek), confirmDuplicate = true))
            assertEquals(2, repository.queued.size)
            assertEquals(2, sync.requests)
        }

    @Test
    fun `a different amount or recipient is not a duplicate`() =
        runTest {
            sendMoney(alice, bob, Money(1_250, sek))

            assertEquals(SendResult.Queued, sendMoney(alice, bob, Money(1_251, sek)))
            assertEquals(SendResult.Queued, sendMoney(alice, carol, Money(1_250, sek)))
            assertEquals(3, repository.queued.size)
        }

    @Test
    fun `the same send after the duplicate window queues without prompting`() =
        runTest {
            sendMoney(alice, bob, Money(1_250, sek))
            now = now.plus(SendMoney.DUPLICATE_WINDOW).plus(Duration.ofMillis(1))
            repository.nowEpochMs = now.toEpochMilli()

            assertEquals(SendResult.Queued, sendMoney(alice, bob, Money(1_250, sek)))
            assertEquals(2, repository.queued.size)
        }

    @Test
    fun `a send exactly at the two minute boundary is still a possible duplicate`() =
        runTest {
            sendMoney(alice, bob, Money(1_250, sek))
            now = now.plus(SendMoney.DUPLICATE_WINDOW)
            repository.nowEpochMs = now.toEpochMilli()

            assertEquals(SendResult.PossibleDuplicate, sendMoney(alice, bob, Money(1_250, sek)))
            assertEquals(1, repository.queued.size)
        }

    @Test
    fun `a funds refusal waits for the refresh and queues when the fresh balance covers it`() =
        runTest {
            repository.balanceStale = true

            assertEquals(SendResult.Queued, sendMoney(alice, bob, Money(100, sek)))

            assertEquals(listOf(QueuedTransfer(alice.id, bob.id, Money(100, sek))), repository.queued)
            assertEquals(1, sync.refreshes)
            assertEquals(1, sync.requests)
        }

    private fun wallet(
        id: String,
        currency: CurrencyCode,
    ) = Wallet(AccountId(id), id, Money(10_000, currency), Money(10_000, currency))
}
