package dev.ledgerforge.wallet.core.domain.model

import dev.ledgerforge.wallet.core.money.CurrencyCode
import java.time.Duration

/**
 * Demo send limits. [EXAMPLE] uses the sample amounts from the issue, not a decision of the
 * owner. Caps are major units, converted with [CurrencyCode.exponent] so JPY and KWD stay exact.
 */
data class SendLimits(
    val perTransferMajor: Long,
    val rollingWindowMajor: Long,
    val window: Duration,
) {
    fun perTransferMinor(currency: CurrencyCode): Long = toMinor(perTransferMajor, currency)

    fun rollingWindowMinor(currency: CurrencyCode): Long = toMinor(rollingWindowMajor, currency)

    companion object {
        /** Sample values: 5,000 per transfer and 10,000 per rolling 24 hours. Not owner policy. */
        val EXAMPLE: SendLimits = SendLimits(perTransferMajor = 5_000, rollingWindowMajor = 10_000, window = Duration.ofHours(24))

        private fun toMinor(
            major: Long,
            currency: CurrencyCode,
        ): Long {
            var factor = 1L
            repeat(currency.exponent) { factor = Math.multiplyExact(factor, 10L) }
            return Math.multiplyExact(major, factor)
        }
    }
}
