package dev.ledgerforge.wallet.core.domain.model

import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TransferProblemTest {
    private val sek = CurrencyCode.of("SEK")
    private val alice = Wallet(AccountId("alice"), "Alice", Money(10_000, sek), Money(8_000, sek))
    private val bob = Wallet(AccountId("bob"), "Bob", Money(0, sek), Money(0, sek))

    @Test
    fun `a positive amount the available balance covers is fine`() {
        assertNull(checkTransfer(alice, bob, Money(1, sek)))
        assertNull(checkTransfer(alice, bob, Money(8_000, sek)))
    }

    @Test
    fun `the available balance counts, not the posted one`() {
        assertEquals(TransferProblem.InsufficientFunds, checkTransfer(alice, bob, Money(8_001, sek)))
    }

    @Test
    fun `zero and negative amounts are refused first`() {
        assertEquals(TransferProblem.AmountNotPositive, checkTransfer(alice, alice, Money(0, sek)))
        assertEquals(TransferProblem.AmountNotPositive, checkTransfer(alice, bob, Money(-5, sek)))
    }

    @Test
    fun `a wallet can't pay itself`() {
        assertEquals(TransferProblem.SameWallet, checkTransfer(alice, alice, Money(100, sek)))
    }

    @Test
    fun `the amount and both wallets share one currency`() {
        val eur = CurrencyCode.of("EUR")
        val euros = Wallet(AccountId("euros"), "Euros", Money(10_000, eur), Money(10_000, eur))

        assertEquals(TransferProblem.CurrencyMismatch, checkTransfer(alice, bob, Money(100, eur)))
        assertEquals(TransferProblem.CurrencyMismatch, checkTransfer(alice, euros, Money(100, sek)))
    }
}
