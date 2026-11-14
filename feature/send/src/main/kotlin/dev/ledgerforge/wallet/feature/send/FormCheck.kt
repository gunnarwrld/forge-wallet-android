package dev.ledgerforge.wallet.feature.send

import dev.ledgerforge.wallet.core.domain.model.TransferProblem
import dev.ledgerforge.wallet.core.domain.model.checkTransfer
import dev.ledgerforge.wallet.core.money.MoneyParseError
import dev.ledgerforge.wallet.core.money.MoneyParseResult
import dev.ledgerforge.wallet.core.money.MoneyParser

/** What a send form describes, or why it can't be sent. */
internal sealed interface FormCheck {
    data class Ready(
        val draft: TransferDraft,
    ) : FormCheck

    data class Refused(
        val error: SendError,
    ) : FormCheck
}

/** Checks [form] against the wallets as last pulled. Null until both wallets are known. */
internal fun SendModel.check(form: SendStep.Editing): FormCheck? {
    val source = source ?: return null
    val destination = destination ?: return null
    return when (val parsed = MoneyParser.parse(form.amountText, source.availableBalance.currency)) {
        is MoneyParseResult.Failure -> {
            FormCheck.Refused(parsed.error.toSendError())
        }

        is MoneyParseResult.Success -> {
            checkTransfer(source, destination, parsed.money)?.let { FormCheck.Refused(it.toSendError()) }
                ?: FormCheck.Ready(TransferDraft(source, destination, parsed.money))
        }
    }
}

internal fun TransferProblem.toSendError(): SendError =
    when (this) {
        TransferProblem.AmountNotPositive -> SendError.AmountNotPositive
        TransferProblem.SameWallet -> SendError.SameWallet
        TransferProblem.CurrencyMismatch -> SendError.CurrencyMismatch
        TransferProblem.InsufficientFunds -> SendError.InsufficientFunds
    }

private fun MoneyParseError.toSendError(): SendError =
    when (this) {
        MoneyParseError.Empty -> SendError.AmountEmpty
        MoneyParseError.InvalidCharacter, MoneyParseError.TooManyDecimalSeparators -> SendError.AmountInvalid
        MoneyParseError.TooManyFractionDigits -> SendError.TooManyDecimals
        MoneyParseError.Overflow -> SendError.AmountTooLarge
    }
