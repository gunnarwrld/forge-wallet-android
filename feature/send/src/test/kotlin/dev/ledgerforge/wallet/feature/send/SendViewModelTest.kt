package dev.ledgerforge.wallet.feature.send

import app.cash.turbine.test
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.usecase.SendMoney
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import dev.ledgerforge.wallet.core.testing.FakeSyncRequester
import dev.ledgerforge.wallet.core.testing.FakeWalletRepository
import dev.ledgerforge.wallet.core.testing.MainDispatcherRule
import dev.ledgerforge.wallet.core.testing.QueuedTransfer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SendViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val sek = CurrencyCode.of("SEK")
    private val alice = wallet("alice", "Alice")
    private val bob = wallet("bob", "Bob")
    private val carol = wallet("carol", "Carol")

    private val repository = FakeWalletRepository()
    private val sync = FakeSyncRequester()
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val confirmation = FakeTransferConfirmation()
    private val viewModel by lazy { SendViewModel(repository, SendMoney(repository, sync, clock), confirmation) }

    @Before
    fun setUp() {
        repository.wallets.value = listOf(alice, bob, carol)
        repository.nowEpochMs = now.toEpochMilli()
    }

    private suspend fun currentState() = viewModel.state.first { it.wallets.isNotEmpty() }

    @Test
    fun `starts with two different wallets selected`() =
        runTest {
            val state = currentState()

            assertEquals(alice, state.source)
            assertEquals(bob, state.destination)
            assertEquals("", state.amountText)
            assertNull(state.error)
        }

    @Test
    fun `selecting wallets and typing updates the form`() =
        runTest {
            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.SelectSource(carol.id))
                viewModel.onIntent(SendIntent.SelectDestination(alice.id))
                viewModel.onIntent(SendIntent.EditAmount("12.50"))

                val state = expectMostRecentItem()
                assertEquals(carol, state.source)
                assertEquals(alice, state.destination)
                assertEquals("12.50", state.amountText)
            }
        }

    @Test
    fun `reviewing parses the amount exactly and confirming queues it`() =
        runTest {
            viewModel.effects.test {
                viewModel.onIntent(SendIntent.EditAmount("12,50"))
                viewModel.onIntent(SendIntent.Review)
                val review = currentState()
                assertEquals(SendStep.Review, review.step)
                assertEquals(Money(1_250, sek), review.reviewAmount)
                assertTrue(repository.queued.isEmpty())

                viewModel.onIntent(SendIntent.Confirm)

                assertEquals(SendEffect.Queued, awaitItem())
                assertEquals(listOf(QueuedTransfer(alice.id, bob.id, Money(1_250, sek))), repository.queued)
                assertEquals(1, sync.requests)
            }
        }

    @Test
    fun `a double tap queues one transfer`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            repository.queueGate = gate
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Review)

            viewModel.onIntent(SendIntent.Confirm)
            viewModel.onIntent(SendIntent.Confirm)
            gate.complete(Unit)

            assertEquals(1, repository.queued.size)
        }

    @Test
    fun `tapping again after the transfer is queued does not queue another`() =
        runTest {
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Review)

            viewModel.onIntent(SendIntent.Confirm)
            viewModel.onIntent(SendIntent.Confirm)

            assertEquals(1, repository.queued.size)
        }

    @Test
    fun `input it cannot read exactly is an error and queues nothing`() =
        runTest {
            val cases =
                mapOf(
                    "" to SendError.AmountEmpty,
                    "12a" to SendError.AmountInvalid,
                    "1,000.50" to SendError.AmountInvalid,
                    "12.505" to SendError.TooManyDecimals,
                    "99999999999999999999" to SendError.AmountTooLarge,
                )
            viewModel.state.test {
                awaitItem()
                cases.forEach { (input, expected) ->
                    viewModel.onIntent(SendIntent.EditAmount(input))
                    viewModel.onIntent(SendIntent.Review)

                    val state = expectMostRecentItem()
                    assertEquals(expected, state.error, "for '$input'")
                    assertEquals(SendStep.Edit, state.step, "for '$input'")
                }
            }
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `rules it can check before review keep the user editing`() =
        runTest {
            viewModel.state.test {
                awaitItem()

                viewModel.onIntent(SendIntent.EditAmount("0"))
                viewModel.onIntent(SendIntent.Review)
                assertEquals(SendError.AmountNotPositive, expectMostRecentItem().error)

                viewModel.onIntent(SendIntent.EditAmount("10"))
                viewModel.onIntent(SendIntent.SelectDestination(alice.id))
                viewModel.onIntent(SendIntent.Review)
                val state = expectMostRecentItem()
                assertEquals(SendError.SameWallet, state.error)
                assertEquals(SendStep.Edit, state.step)
            }
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `a refusal on confirm returns to editing with the error`() =
        runTest {
            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.EditAmount("10"))
                viewModel.onIntent(SendIntent.Review)
                repository.nextQueueResult = QueueResult.InsufficientFunds
                viewModel.onIntent(SendIntent.Confirm)

                val state = expectMostRecentItem()
                assertEquals(SendError.InsufficientFunds, state.error)
                assertEquals(SendStep.Edit, state.step)
                assertEquals(false, state.isSubmitting)
                assertEquals("10", state.amountText)
            }
        }

    @Test
    fun `a transfer over the per-transfer cap shows its own error`() =
        runTest {
            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.EditAmount("10"))
                viewModel.onIntent(SendIntent.Review)
                repository.nextQueueResult = QueueResult.ExceedsTransferLimit
                viewModel.onIntent(SendIntent.Confirm)

                assertEquals(SendError.ExceedsTransferLimit, expectMostRecentItem().error)
            }
        }

    @Test
    fun `a transfer over the rolling limit shows its own error`() =
        runTest {
            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.EditAmount("10"))
                viewModel.onIntent(SendIntent.Review)
                repository.nextQueueResult = QueueResult.ExceedsDailyLimit
                viewModel.onIntent(SendIntent.Confirm)

                assertEquals(SendError.ExceedsDailyLimit, expectMostRecentItem().error)
            }
        }

    @Test
    fun `a missing source wallet is not shown as insufficient funds`() =
        runTest {
            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.EditAmount("10"))
                viewModel.onIntent(SendIntent.Review)
                repository.nextQueueResult = QueueResult.UnknownAccount
                viewModel.onIntent(SendIntent.Confirm)

                val state = expectMostRecentItem()
                assertEquals(SendError.UnknownAccount, state.error)
                assertEquals(SendStep.Edit, state.step)
            }
            assertEquals(0, sync.refreshes)
        }

    @Test
    fun `a refusal after a refresh that did not finish says the balance could not be refreshed`() =
        runTest {
            sync.refreshCompletes = false
            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.EditAmount("10"))
                viewModel.onIntent(SendIntent.Review)
                repository.nextQueueResult = QueueResult.InsufficientFunds
                viewModel.onIntent(SendIntent.Confirm)

                val state = expectMostRecentItem()
                assertEquals(SendError.InsufficientFundsUnrefreshed, state.error)
                assertEquals(SendStep.Edit, state.step)
            }
        }

    @Test
    fun `confirm without review queues nothing`() =
        runTest {
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Confirm)

            assertEquals(SendStep.Edit, currentState().step)
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `going back from review keeps the form and allows changes`() =
        runTest {
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.BackToEdit)
            viewModel.onIntent(SendIntent.SelectDestination(carol.id))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.Confirm)

            assertEquals(listOf(QueuedTransfer(alice.id, carol.id, Money(1_000, sek))), repository.queued)
        }

    @Test
    fun `editing the amount clears the error`() =
        runTest {
            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.Review)
                assertEquals(SendError.AmountEmpty, expectMostRecentItem().error)

                viewModel.onIntent(SendIntent.EditAmount("1"))
                assertNull(expectMostRecentItem().error)
            }
        }

    @Test
    fun `a second identical send asks for confirmation and queues nothing`() =
        runTest {
            repository.queueTransfer(alice.id, bob.id, Money(1_000, sek))
            viewModel.onIntent(SendIntent.EditAmount("10"))

            viewModel.state.test {
                awaitItem()
                viewModel.onIntent(SendIntent.Review)
                viewModel.onIntent(SendIntent.Confirm)
                val state = expectMostRecentItem()
                assertTrue(state.confirmDuplicate)
                assertFalse(state.isSubmitting)
                assertEquals(SendStep.Review, state.step, "the prompt is asked on the review step")
            }
            assertEquals(1, repository.queued.size)
            assertEquals(0, confirmation.calls, "no fingerprint is asked for before the duplicate question")
        }

    @Test
    fun `cancelling the duplicate prompt queues nothing more`() =
        runTest {
            repository.queueTransfer(alice.id, bob.id, Money(1_000, sek))
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.Confirm)
            viewModel.state.first { it.confirmDuplicate }

            viewModel.onIntent(SendIntent.DismissDuplicate)

            val state = viewModel.state.first { !it.confirmDuplicate && it.wallets.isNotEmpty() }
            assertFalse(state.confirmDuplicate)
            assertEquals(1, repository.queued.size)
        }

    @Test
    fun `confirming the duplicate prompt queues exactly one more transfer`() =
        runTest {
            repository.queueTransfer(alice.id, bob.id, Money(1_000, sek))
            viewModel.effects.test {
                viewModel.onIntent(SendIntent.EditAmount("10"))
                viewModel.onIntent(SendIntent.Review)
                viewModel.onIntent(SendIntent.Confirm)
                viewModel.state.first { it.confirmDuplicate }
                expectNoEvents()

                viewModel.onIntent(SendIntent.ConfirmDuplicate)
                assertEquals(SendEffect.Queued, awaitItem())
            }
            assertEquals(2, repository.queued.size)
            assertEquals(1, sync.requests)
            assertEquals(1, confirmation.calls, "sending again still asks for the fingerprint, once")
        }

    @Test
    fun `cancelling the fingerprint after sending again queues nothing more`() =
        runTest {
            repository.queueTransfer(alice.id, bob.id, Money(1_000, sek))
            confirmation.result = ConfirmationResult.Cancelled
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.Confirm)
            viewModel.state.first { it.confirmDuplicate }

            viewModel.onIntent(SendIntent.ConfirmDuplicate)

            val state = viewModel.state.first { !it.isConfirming && !it.confirmDuplicate && it.wallets.isNotEmpty() }
            assertEquals(SendStep.Review, state.step)
            assertEquals(1, repository.queued.size)
        }

    @Test
    fun `a different amount after a recent send queues without prompting`() =
        runTest {
            repository.queueTransfer(alice.id, bob.id, Money(1_000, sek))
            viewModel.effects.test {
                viewModel.onIntent(SendIntent.EditAmount("11"))
                viewModel.onIntent(SendIntent.Review)
                viewModel.onIntent(SendIntent.Confirm)
                assertEquals(SendEffect.Queued, awaitItem())
            }
            assertEquals(2, repository.queued.size)
            assertFalse(viewModel.state.first { it.wallets.isNotEmpty() }.confirmDuplicate)
        }

    @Test
    fun `no effect fires until the transfer is safely queued`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            repository.queueGate = gate
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Review)

            viewModel.effects.test {
                viewModel.onIntent(SendIntent.Confirm)
                expectNoEvents()
                assertTrue(repository.queued.isEmpty())

                gate.complete(Unit)
                assertEquals(SendEffect.Queued, awaitItem())
            }
        }

    @Test
    fun `confirm does not queue until the prompt succeeds`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            confirmation.gate = gate
            viewModel.onIntent(SendIntent.EditAmount("12.50"))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.Confirm)

            assertEquals(emptyList(), repository.queued)
            assertEquals(SendStep.Review, currentState().step)
            assertEquals(true, currentState().isConfirming)
            assertEquals(Money(1_250, sek), currentState().reviewAmount)

            gate.complete(Unit)
            yield()

            assertEquals(listOf(QueuedTransfer(alice.id, bob.id, Money(1_250, sek))), repository.queued)
        }

    @Test
    fun `cancelling the prompt leaves the review and queues nothing`() =
        runTest {
            confirmation.result = ConfirmationResult.Cancelled
            viewModel.onIntent(SendIntent.EditAmount("12.50"))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.Confirm)

            val state = currentState()
            assertEquals(SendStep.Review, state.step)
            assertEquals(false, state.isConfirming)
            assertEquals(Money(1_250, sek), state.reviewAmount)
            assertNull(state.error, "cancelling is the user's choice, not an error")
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `a failed prompt leaves the review with an error and queues nothing`() =
        runTest {
            confirmation.result = ConfirmationResult.Failed
            viewModel.onIntent(SendIntent.EditAmount("12.50"))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.Confirm)

            val state = currentState()
            assertEquals(SendStep.Review, state.step)
            assertEquals(false, state.isConfirming)
            assertEquals(SendError.ConfirmationFailed, state.error, "the user is told, not left with a spinner that stops")
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `a phone without a screen lock cannot send and is told why`() =
        runTest {
            confirmation.result = ConfirmationResult.NoScreenLock
            viewModel.onIntent(SendIntent.EditAmount("12.50"))
            viewModel.onIntent(SendIntent.Review)
            viewModel.onIntent(SendIntent.Confirm)

            val state = currentState()
            assertEquals(SendStep.Review, state.step)
            assertEquals(false, state.isConfirming)
            assertEquals(SendError.ScreenLockRequired, state.error)
            assertEquals(emptyList(), repository.queued)
        }

    @Test
    fun `a second confirm while the prompt is up is ignored`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            confirmation.gate = gate
            viewModel.onIntent(SendIntent.EditAmount("10"))
            viewModel.onIntent(SendIntent.Review)

            viewModel.onIntent(SendIntent.Confirm)
            viewModel.onIntent(SendIntent.Confirm)
            gate.complete(Unit)
            yield()

            assertEquals(1, confirmation.calls)
            assertEquals(1, repository.queued.size)
            assertEquals(listOf(QueuedTransfer(alice.id, bob.id, Money(1_000, sek))), repository.queued)
        }

    private fun wallet(
        id: String,
        name: String,
    ) = Wallet(AccountId(id), name, Money(100_000, sek), Money(100_000, sek))
}

private class FakeTransferConfirmation : TransferConfirmation {
    var result = ConfirmationResult.Confirmed
    var calls = 0
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun confirm(): ConfirmationResult {
        calls++
        gate?.await()
        return result
    }
}
