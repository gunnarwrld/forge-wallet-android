package dev.ledgerforge.wallet.feature.send

import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class SendReducerTest {
    private val sek = CurrencyCode.of("SEK")
    private val alice = AccountId("alice")
    private val bob = AccountId("bob")
    private val tenSek = Money(1_000, sek)

    private val editing = SendForm(sourceId = alice, destinationId = bob, amountText = "10")
    private val reviewing = reduce(editing, SendAction.ReviewOpened(alice, bob, tenSek))
    private val confirming = reduce(reviewing, SendAction.ConfirmationStarted)
    private val submitting = reduce(confirming, SendAction.SubmitStarted)

    @Test
    fun `opening the review pins the wallets and the exact amount`() {
        val form = reduce(SendForm(amountText = "10"), SendAction.ReviewOpened(alice, bob, tenSek))

        assertEquals(SendStep.Review, form.step)
        assertEquals(alice, form.sourceId)
        assertEquals(bob, form.destinationId)
        assertEquals(tenSek, form.reviewAmount)
        assertNull(form.error)
    }

    @Test
    fun `the form cannot change while reviewing`() {
        val actions =
            listOf(
                SendAction.SourceSelected(bob),
                SendAction.DestinationSelected(alice),
                SendAction.AmountEdited("99"),
                SendAction.ReviewRefused(SendError.AmountEmpty),
                SendAction.ReviewOpened(bob, alice, Money(1, sek)),
                SendAction.SubmitStarted,
                SendAction.ConfirmationCancelled,
            )
        actions.forEach { assertSame(reviewing, reduce(reviewing, it), "for $it") }
    }

    @Test
    fun `going back to edit keeps the form and drops the reviewed amount`() {
        val form = reduce(reviewing, SendAction.BackToEdit)

        assertEquals(SendStep.Edit, form.step)
        assertEquals("10", form.amountText)
        assertNull(form.reviewAmount)
    }

    @Test
    fun `confirmation starts only from review and only once`() {
        assertSame(editing, reduce(editing, SendAction.ConfirmationStarted))
        assertEquals(true, confirming.isConfirming)
        assertEquals(SendStep.Review, confirming.step)
        assertEquals(tenSek, confirming.reviewAmount)
        assertSame(confirming, reduce(confirming, SendAction.ConfirmationStarted))
    }

    @Test
    fun `cancelling confirmation stays on review without queueing`() {
        val form = reduce(confirming, SendAction.ConfirmationCancelled)

        assertEquals(SendStep.Review, form.step)
        assertEquals(false, form.isConfirming)
        assertEquals(tenSek, form.reviewAmount)
    }

    @Test
    fun `a refused confirmation stays on review with the error and queues nothing`() {
        val form = reduce(confirming, SendAction.ConfirmationRefused(SendError.ScreenLockRequired))

        assertEquals(false, form.isConfirming)
        assertEquals(false, form.isSubmitting)
        assertEquals(SendStep.Review, form.step)
        assertEquals(tenSek, form.reviewAmount)
        assertEquals(SendError.ScreenLockRequired, form.error)
    }

    @Test
    fun `confirming again clears the previous confirmation error`() {
        val refused = reduce(confirming, SendAction.ConfirmationRefused(SendError.ConfirmationFailed))

        val again = reduce(refused, SendAction.ConfirmationStarted)
        assertEquals(true, again.isConfirming)
        assertNull(again.error)
    }

    @Test
    fun `a confirmation refusal outside a confirmation changes nothing`() {
        assertSame(reviewing, reduce(reviewing, SendAction.ConfirmationRefused(SendError.ScreenLockRequired)))
        assertSame(submitting, reduce(submitting, SendAction.ConfirmationRefused(SendError.ConfirmationFailed)))
    }

    @Test
    fun `submitting is only accepted once confirmation has started`() {
        assertSame(reviewing, reduce(reviewing, SendAction.SubmitStarted))
        assertEquals(true, submitting.isSubmitting)
        assertEquals(false, submitting.isConfirming)
        assertSame(submitting, reduce(submitting, SendAction.SubmitStarted))
    }

    @Test
    fun `nothing but a failure changes the form while submitting`() {
        val actions =
            listOf(
                SendAction.SourceSelected(bob),
                SendAction.AmountEdited("99"),
                SendAction.BackToEdit,
                SendAction.ReviewOpened(bob, alice, Money(1, sek)),
                SendAction.ConfirmationStarted,
                SendAction.ConfirmationCancelled,
            )
        actions.forEach { assertSame(submitting, reduce(submitting, it), "for $it") }
    }

    @Test
    fun `a failed submit returns to editing with the error`() {
        val form = reduce(submitting, SendAction.SubmitFailed(SendError.InsufficientFunds))

        assertEquals(SendStep.Edit, form.step)
        assertEquals(false, form.isSubmitting)
        assertEquals(SendError.InsufficientFunds, form.error)
        assertNull(form.reviewAmount)
        assertEquals("10", form.amountText)
    }

    @Test
    fun `a suspected duplicate stops submitting and asks on the review step`() {
        val form = reduce(submitting, SendAction.DuplicateSuspected)

        assertEquals(false, form.isSubmitting)
        assertEquals(true, form.confirmDuplicate)
        assertEquals(SendStep.Review, form.step)
        assertEquals(tenSek, form.reviewAmount)
    }

    @Test
    fun `a duplicate found before the prompt ends the confirmation and asks on the review step`() {
        val form = reduce(confirming, SendAction.DuplicateSuspected)

        assertEquals(false, form.isConfirming)
        assertEquals(true, form.confirmDuplicate)
        assertEquals(SendStep.Review, form.step)
        assertEquals(tenSek, form.reviewAmount)
    }

    @Test
    fun `answering the duplicate prompt clears it`() {
        val asking = reduce(confirming, SendAction.DuplicateSuspected)

        assertEquals(false, reduce(asking, SendAction.DuplicateDismissed).confirmDuplicate)
        val again = reduce(asking, SendAction.ConfirmationStarted)
        assertEquals(true, again.isConfirming)
        assertEquals(false, again.confirmDuplicate)
        assertEquals(false, reduce(asking, SendAction.BackToEdit).confirmDuplicate)
    }

    @Test
    fun `a duplicate suspicion outside a confirm changes nothing`() {
        assertSame(reviewing, reduce(reviewing, SendAction.DuplicateSuspected))
        assertSame(editing, reduce(editing, SendAction.DuplicateSuspected))
    }

    @Test
    fun `editing clears an error`() {
        val refused = reduce(editing, SendAction.ReviewRefused(SendError.AmountInvalid))
        assertEquals(SendError.AmountInvalid, refused.error)

        assertNull(reduce(refused, SendAction.AmountEdited("11")).error)
    }

    @Test
    fun `review validation catches what can be checked locally`() {
        val a = wallet("alice", sek)
        val b = wallet("bob", sek)
        val eur = wallet("eve", CurrencyCode.of("EUR"))

        assertEquals(SendAction.ReviewOpened(a.id, b.id, Money(1_250, sek)), reviewAction(a, b, "12,50"))
        assertEquals(SendAction.ReviewRefused(SendError.AmountEmpty), reviewAction(a, b, ""))
        assertEquals(SendAction.ReviewRefused(SendError.AmountNotPositive), reviewAction(a, b, "0"))
        assertEquals(SendAction.ReviewRefused(SendError.SameWallet), reviewAction(a, a, "1"))
        assertEquals(SendAction.ReviewRefused(SendError.CurrencyMismatch), reviewAction(a, eur, "1"))
    }

    private fun wallet(
        id: String,
        currency: CurrencyCode,
    ) = Wallet(AccountId(id), id, Money(100_000, currency), Money(100_000, currency))
}
