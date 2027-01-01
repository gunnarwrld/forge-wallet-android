package dev.ledgerforge.wallet

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowCaptureTest {
    @Test
    fun `release builds hide balances from capture and Recents`() {
        assertTrue(hideBalancesFromCapture(debug = false))
    }

    @Test
    fun `debug builds leave screenshots enabled`() {
        assertFalse(hideBalancesFromCapture(debug = true))
    }
}
