package dev.ledgerforge.wallet.feature.send

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.TransferFailure
import dev.ledgerforge.wallet.core.domain.model.TransferProblem
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.usecase.SendResult
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import dev.ledgerforge.wallet.feature.send.SendEvent.AuthFinished
import dev.ledgerforge.wallet.feature.send.SendEvent.Confirm
import dev.ledgerforge.wallet.feature.send.SendEvent.Continue
import dev.ledgerforge.wallet.feature.send.SendEvent.Edit
import dev.ledgerforge.wallet.feature.send.SendEvent.EditAmount
import dev.ledgerforge.wallet.feature.send.SendEvent.QueueFinished
import dev.ledgerforge.wallet.feature.send.SendEvent.SelectDestination
import dev.ledgerforge.wallet.feature.send.SendEvent.SelectSource
import dev.ledgerforge.wallet.feature.send.SendEvent.StatusChanged
import dev.ledgerforge.wallet.feature.send.SendEvent.WalletsChanged
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SendReducerTest {
    private val sek = CurrencyCode.of("SEK")
    private val alice = wallet("alice", 100_000)
    private val bob = wallet("bob", 25_000)
    private val start = SendModel(wallets = listOf(alice, bob))

    private fun reduce(
        model: SendModel,
        vararg events: SendEvent,
    ): Next = events.fold(Next(model)) { next, event -> SendReducer.reduce(next.model, event) }

    private fun draft(minor: Long) = TransferDraft(alice, bob, Money(minor, sek))

    private fun reviewing(minor: Long) = start.copy(step = SendStep.Reviewing(draft(minor)))

    private fun errorAfter(
        model: SendModel,
        vararg events: SendEvent,
    ) = (reduce(model, *events, Continue).model.step as SendStep.Editing).error

    @Test
    fun `the form starts with two different wallets`() {
        assertEquals(alice, start.source)
        assertEquals(bob, start.destination)
    }

    @Test
    fun `continue with an amount the wallet covers goes to review`() {
        val next = reduce(start, EditAmount("12,50"), Continue)

        assertEquals(SendStep.Reviewing(draft(1_250)), next.model.step)
        assertNull(next.effect)
    }

    @Test
    fun `continue keeps the form and says why when the amount can't be read exactly`() {
        mapOf(
            "" to SendError.AmountEmpty,
            "12a" to SendError.AmountInvalid,
            "1,000.50" to SendError.AmountInvalid,
            "12.505" to SendError.TooManyDecimals,
            "99999999999999999999" to SendError.AmountTooLarge,
        ).forEach { (input, error) ->
            assertEquals(
                SendStep.Editing(amountText = input, error = error),
                reduce(start, EditAmount(input), Continue).model.step,
                "for '$input'",
            )
        }
    }

    @Test
    fun `continue refuses what the device can already tell is wrong`() {
        assertEquals(SendError.AmountNotPositive, errorAfter(start, EditAmount("0")))
        assertEquals(SendError.InsufficientFunds, errorAfter(start, EditAmount("1000.01")))
        assertEquals(SendError.SameWallet, errorAfter(start, SelectDestination(alice.id), EditAmount("1")))

        val euros = Wallet(AccountId("euros"), "Euros", Money(10_000, CurrencyCode.of("EUR")), Money(10_000, CurrencyCode.of("EUR")))
        assertEquals(SendError.CurrencyMismatch, errorAfter(start.copy(wallets = listOf(alice, euros)), EditAmount("1")))
    }

    @Test
    fun `a funds refusal asks for fresh balances, and other refusals don't`() {
        assertEquals(SendEffect.RefreshBalances, reduce(start, EditAmount("1000.01"), Continue).effect)

        listOf("", "0", "12a", "12.505").forEach { input ->
            assertNull(reduce(start, EditAmount(input), Continue).effect, "for '$input'")
        }
        assertNull(reduce(start, SelectDestination(alice.id), EditAmount("1"), Continue).effect)
    }

    @Test
    fun `fresh balances that cover the amount clear the funds error`() {
        val refused = reduce(start, EditAmount("1000.01"), Continue).model
        val toppedUp = alice.copy(availableBalance = Money(100_001, sek))

        val next = reduce(refused, WalletsChanged(listOf(toppedUp, bob)))

        // Cleared, not reviewed: moving on still takes a tap.
        assertEquals(SendStep.Editing(amountText = "1000.01"), next.model.step)
        assertNull(next.effect)
    }

    @Test
    fun `fresh balances that still fall short keep the funds error`() {
        val refused = reduce(start, EditAmount("1000.01"), Continue).model
        val stillShort = alice.copy(availableBalance = Money(100_000, sek))

        val next = reduce(refused, WalletsChanged(listOf(stillShort, bob)))

        assertEquals(SendStep.Editing(amountText = "1000.01", error = SendError.InsufficientFunds), next.model.step)
    }

    @Test
    fun `fresh balances leave other errors alone`() {
        val refused = reduce(start, EditAmount("0"), Continue).model

        val next = reduce(refused, WalletsChanged(listOf(alice.copy(availableBalance = Money(200_000, sek)), bob)))

        assertEquals(SendStep.Editing(amountText = "0", error = SendError.AmountNotPositive), next.model.step)
    }

    @Test
    fun `choosing wallets changes the defaults`() {
        val model = reduce(start, SelectSource(bob.id), SelectDestination(alice.id)).model

        assertEquals(bob, model.source)
        assertEquals(alice, model.destination)
    }

    @Test
    fun `editing the form clears the error`() {
        val failed = reduce(start, Continue).model
        assertEquals(SendError.AmountEmpty, (failed.step as SendStep.Editing).error)

        assertNull((reduce(failed, EditAmount("1")).model.step as SendStep.Editing).error)
    }

    @Test
    fun `edit from review goes back to the form with the same choices`() {
        assertEquals(SendStep.Editing(alice.id, bob.id, "12.50"), reduce(reviewing(1_250), Edit).model.step)
    }

    @Test
    fun `confirming below the threshold queues straight away`() {
        val next = reduce(reviewing(9_999), Confirm)

        assertEquals(SendStep.Queuing(draft(9_999)), next.model.step)
        assertEquals(SendEffect.Queue(draft(9_999)), next.effect)
    }

    @Test
    fun `confirming at the threshold asks for a fingerprint first`() {
        val next = reduce(reviewing(10_000), Confirm)

        assertEquals(SendStep.AwaitingAuth(draft(10_000)), next.model.step)
        assertEquals(SendEffect.Authenticate(draft(10_000)), next.effect)
    }

    @Test
    fun `a confirmed fingerprint queues the transfer`() {
        val next = reduce(reviewing(10_000), Confirm, AuthFinished(AuthResult.Succeeded))

        assertEquals(SendStep.Queuing(draft(10_000)), next.model.step)
        assertEquals(SendEffect.Queue(draft(10_000)), next.effect)
    }

    @Test
    fun `a cancelled prompt goes back to review quietly, and a failed one says why`() {
        assertEquals(
            SendStep.Reviewing(draft(10_000)),
            reduce(reviewing(10_000), Confirm, AuthFinished(AuthResult.Cancelled)).model.step,
        )
        assertEquals(
            SendStep.Reviewing(draft(10_000), AuthProblem.Failed),
            reduce(reviewing(10_000), Confirm, AuthFinished(AuthResult.Failed)).model.step,
        )
        assertEquals(
            SendStep.Reviewing(draft(10_000), AuthProblem.Unavailable),
            reduce(reviewing(10_000), Confirm, AuthFinished(AuthResult.Unavailable)).model.step,
        )
    }

    @Test
    fun `confirm only works from review, so a double tap queues once`() {
        val queuing = reduce(reviewing(1_000), Confirm).model

        val again = SendReducer.reduce(queuing, Confirm)

        assertEquals(queuing, again.model)
        assertNull(again.effect)
    }

    @Test
    fun `a queued transfer is followed by its id`() {
        val next = reduce(reviewing(1_000), Confirm, QueueFinished(SendResult.Queued("t1")))

        assertEquals(SendStep.Queued(draft(1_000), "t1"), next.model.step)
        assertEquals(SendEffect.Observe("t1"), next.effect)
    }

    @Test
    fun `a refusal from the queue goes back to the form with the reason`() {
        val next = reduce(reviewing(1_000), Confirm, QueueFinished(SendResult.Refused(TransferProblem.InsufficientFunds)))

        assertEquals(SendStep.Editing(alice.id, bob.id, "10.00", SendError.InsufficientFunds), next.model.step)
        assertNull(next.effect)
    }

    @Test
    fun `status updates settle or fail a queued transfer`() {
        val queued = reduce(reviewing(1_000), Confirm, QueueFinished(SendResult.Queued("t1"))).model

        assertEquals(queued, reduce(queued, StatusChanged(ActivityStatus.Pending)).model)
        assertEquals(SendStep.Settled(draft(1_000)), reduce(queued, StatusChanged(ActivityStatus.Settled)).model.step)
        assertEquals(SendStep.Settled(draft(1_000)), reduce(queued, StatusChanged(ActivityStatus.Posted)).model.step)
        assertEquals(
            SendStep.Failed(draft(1_000), TransferFailure.InsufficientFunds),
            reduce(queued, StatusChanged(ActivityStatus.Failed(TransferFailure.InsufficientFunds))).model.step,
        )
    }

    @Test
    fun `events that don't fit the current step are ignored`() {
        listOf(
            AuthFinished(AuthResult.Succeeded),
            QueueFinished(SendResult.Queued("t1")),
            StatusChanged(ActivityStatus.Settled),
            Confirm,
            Edit,
        ).forEach { event ->
            val next = SendReducer.reduce(start, event)
            assertEquals(start, next.model, "$event while editing")
            assertNull(next.effect, "$event while editing")
        }

        val review = reviewing(1_000)
        listOf(
            Continue,
            EditAmount("5"),
            SelectSource(bob.id),
            AuthFinished(AuthResult.Succeeded),
            QueueFinished(SendResult.Queued("t1")),
            StatusChanged(ActivityStatus.Settled),
        ).forEach { event ->
            val next = SendReducer.reduce(review, event)
            assertEquals(review, next.model, "$event while reviewing")
            assertNull(next.effect, "$event while reviewing")
        }
    }

    @Test
    fun `new wallet data doesn't disturb a review in progress`() {
        val richer = alice.copy(availableBalance = Money(200_000, sek))

        val next = reduce(reviewing(1_000), WalletsChanged(listOf(richer, bob)))

        assertEquals(SendStep.Reviewing(draft(1_000)), next.model.step)
        assertEquals(listOf(richer, bob), next.model.wallets)
    }

    private fun wallet(
        id: String,
        availableMinor: Long,
    ) = Wallet(AccountId(id), id, Money(availableMinor, sek), Money(availableMinor, sek))
}
