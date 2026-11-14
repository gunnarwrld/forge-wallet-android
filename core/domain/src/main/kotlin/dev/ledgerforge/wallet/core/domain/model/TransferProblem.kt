package dev.ledgerforge.wallet.core.domain.model

import dev.ledgerforge.wallet.core.money.Money

/** Why a transfer can't go ahead, as far as the device can tell before it's queued. */
enum class TransferProblem {
    AmountNotPositive,
    SameWallet,
    CurrencyMismatch,
    InsufficientFunds,
}

/**
 * What stops [amount] going from [source] to [destination], or null if nothing does. The review
 * step shows this before anything is queued, and the outbox checks funds again, atomically, when
 * it queues.
 */
fun checkTransfer(
    source: Wallet,
    destination: Wallet,
    amount: Money,
): TransferProblem? =
    when {
        !amount.isPositive -> TransferProblem.AmountNotPositive
        source.id == destination.id -> TransferProblem.SameWallet
        amount.currency != source.availableBalance.currency -> TransferProblem.CurrencyMismatch
        amount.currency != destination.availableBalance.currency -> TransferProblem.CurrencyMismatch
        amount > source.availableBalance -> TransferProblem.InsufficientFunds
        else -> null
    }
