package dev.ledgerforge.wallet.core.domain.model

import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StepUpPolicyTest {
    @Test
    fun `asks for a fingerprint from 100 in the transfer's own currency`() {
        val sek = CurrencyCode.of("SEK")
        assertFalse(StepUpPolicy.requiresAuthentication(Money(9_999, sek)))
        assertTrue(StepUpPolicy.requiresAuthentication(Money(10_000, sek)))
    }

    @Test
    fun `the threshold follows each currency's exponent`() {
        val jpy = CurrencyCode.of("JPY")
        val kwd = CurrencyCode.of("KWD")
        assertFalse(StepUpPolicy.requiresAuthentication(Money(99, jpy)))
        assertTrue(StepUpPolicy.requiresAuthentication(Money(100, jpy)))
        assertFalse(StepUpPolicy.requiresAuthentication(Money(99_999, kwd)))
        assertTrue(StepUpPolicy.requiresAuthentication(Money(100_000, kwd)))
    }
}
