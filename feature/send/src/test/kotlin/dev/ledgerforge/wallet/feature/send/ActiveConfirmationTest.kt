package dev.ledgerforge.wallet.feature.send

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ActiveConfirmationTest {
    private class Callback

    private val active = ActiveConfirmation<Callback, String>()
    private val answers = mutableListOf<String>()

    @Test
    fun `the waiting callback can be reconnected until the wait ends`() {
        val callback = Callback()
        active.start(callback) { answers += it }

        assertSame(callback, active.callback(), "a recreated activity reconnects this callback")
        assertSame(callback, active.callback(), "and again after a second rotation")

        active.answer(callback, "confirmed")
        assertNull(active.callback(), "nothing to reconnect once it ended")
    }

    @Test
    fun `a success delivered twice confirms once`() {
        val callback = Callback()
        active.start(callback) { answers += it }

        assertTrue(active.answer(callback, "confirmed"))
        assertFalse(active.answer(callback, "confirmed"))

        assertEquals(listOf("confirmed"), answers)
    }

    @Test
    fun `a success after a cancel is dropped`() {
        val callback = Callback()
        active.start(callback) { answers += it }

        assertTrue(active.answer(callback, "cancelled"))
        assertFalse(active.answer(callback, "confirmed"))

        assertEquals(listOf("cancelled"), answers)
    }

    @Test
    fun `an answer after the wait was cleared is dropped`() {
        val callback = Callback()
        active.start(callback) { answers += it }

        active.clear(callback)

        assertNull(active.callback())
        assertFalse(active.answer(callback, "confirmed"))
        assertEquals(emptyList(), answers)
    }

    @Test
    fun `a late answer from an earlier prompt does not end the next confirmation`() {
        val earlier = Callback()
        active.start(earlier) { answers += "earlier $it" }
        active.clear(earlier)
        val next = Callback()
        active.start(next) { answers += "next $it" }

        assertFalse(active.answer(earlier, "confirmed"))
        active.clear(earlier)
        assertSame(next, active.callback(), "clearing the earlier one leaves the next one waiting")

        assertTrue(active.answer(next, "cancelled"))
        assertEquals(listOf("next cancelled"), answers)
    }

    @Test
    fun `no answer never ends the wait`() {
        active.start(Callback()) { answers += it }

        assertEquals(emptyList(), answers)
    }
}
