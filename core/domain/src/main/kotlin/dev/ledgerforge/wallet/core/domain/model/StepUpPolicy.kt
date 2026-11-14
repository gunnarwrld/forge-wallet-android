package dev.ledgerforge.wallet.core.domain.model

import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money

/** Which transfers need a fingerprint before they're queued. See ADR 0003. */
object StepUpPolicy {
    /** In the transfer's own currency: 100.00 SEK, 100 JPY, 100.000 KWD. */
    const val THRESHOLD_MAJOR_UNITS = 100L

    fun requiresAuthentication(amount: Money): Boolean = amount.minor >= threshold(amount.currency)

    private fun threshold(currency: CurrencyCode): Long = (1..currency.exponent).fold(THRESHOLD_MAJOR_UNITS) { minor, _ -> minor * 10 }
}
