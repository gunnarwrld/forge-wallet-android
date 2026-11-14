package dev.ledgerforge.wallet.feature.send

import app.cash.turbine.test
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.TransferFailure
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.usecase.SendMoney
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import dev.ledgerforge.wallet.core.testing.FakeSyncRequester
import dev.ledgerforge.wallet.core.testing.FakeWalletRepository
import dev.ledgerforge.wallet.core.testing.MainDispatcherRule
import dev.ledgerforge.wallet.feature.send.SendEvent.AuthFinished
import dev.ledgerforge.wallet.feature.send.SendEvent.Confirm
import dev.ledgerforge.wallet.feature.send.SendEvent.Continue
import dev.ledgerforge.wallet.feature.send.SendEvent.EditAmount
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class SendViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val sek = CurrencyCode.of("SEK")
    private val alice = wallet("alice", 100_000)
    private val bob = wallet("bob", 25_000)
    private val repository = FakeWalletRepository().apply { wallets.value = listOf(alice, bob) }
    private val sync = FakeSyncRequester()
    private val viewModel by lazy { SendViewModel(repository, SendMoney(repository, sync), sync) }

    private val step get() = viewModel.state.value.step

    private fun send(vararg events: SendEvent) = events.forEach(viewModel::onEvent)

    private fun draft(minor: Long) = TransferDraft(alice, bob, Money(minor, sek))

    @Test
    fun `a funds refusal on the form refreshes balances, and money that arrives clears it`() =
        runTest {
            send(EditAmount("1000.01"), Continue)

            assertEquals(SendStep.Editing(amountText = "1000.01", error = SendError.InsufficientFunds), step)
            assertEquals(1, sync.immediateRequests)

            repository.wallets.value = listOf(alice.copy(availableBalance = Money(100_001, sek)), bob)

            assertEquals(SendStep.Editing(amountText = "1000.01"), step)
            assertEquals(0, sync.requests)
        }

    @Test
    fun `starts on the form with two different wallets`() {
        assertEquals(SendStep.Editing(), step)
        assertEquals(alice, viewModel.state.value.source)
        assertEquals(bob, viewModel.state.value.destination)
    }

    @Test
    fun `a small transfer goes from review to queued, then follows its status`() =
        runTest {
            send(EditAmount("12.50"), Continue)
            assertEquals(SendStep.Reviewing(draft(1_250)), step)

            send(Confirm)

            assertEquals(SendStep.Queued(draft(1_250), "transfer-1"), step)
            assertEquals(listOf("transfer-1"), repository.observed)
            assertEquals(1, sync.requests)

            repository.transferStatus.value = ActivityStatus.Settled
            assertEquals(SendStep.Settled(draft(1_250)), step)
        }

    @Test
    fun `a large transfer waits for a fingerprint before anything is queued`() =
        runTest {
            viewModel.authenticationRequests.test {
                send(EditAmount("150"), Continue, Confirm)

                assertEquals(draft(15_000), awaitItem())
                assertEquals(SendStep.AwaitingAuth(draft(15_000)), step)
                assertEquals(emptyList(), repository.queued)

                send(AuthFinished(AuthResult.Succeeded))
                assertEquals(SendStep.Queued(draft(15_000), "transfer-1"), step)
            }
        }

    @Test
    fun `a double tap on confirm queues one transfer`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            repository.queueGate = gate

            send(EditAmount("10"), Continue, Confirm, Confirm)
            gate.complete(Unit)

            assertEquals(1, repository.queued.size)
        }

    @Test
    fun `a refusal from the queue goes back to the form with the reason`() =
        runTest {
            repository.nextQueueResult = QueueResult.InsufficientFunds

            send(EditAmount("10"), Continue, Confirm)

            assertEquals(SendStep.Editing(alice.id, bob.id, "10.00", SendError.InsufficientFunds), step)
        }

    @Test
    fun `a transfer Ledger Forge refuses ends as failed`() =
        runTest {
            send(EditAmount("10"), Continue, Confirm)

            repository.transferStatus.value = ActivityStatus.Failed(TransferFailure.InsufficientFunds)

            assertEquals(SendStep.Failed(draft(1_000), TransferFailure.InsufficientFunds), step)
        }

    private fun wallet(
        id: String,
        availableMinor: Long,
    ) = Wallet(AccountId(id), id, Money(availableMinor, sek), Money(availableMinor, sek))
}
