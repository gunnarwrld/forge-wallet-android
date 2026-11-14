package dev.ledgerforge.wallet.feature.send

import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.usecase.SendResult

/**
 * The send flow as a pure function: same model and event in, same model and effect out. Each event
 * only means something in one step, and anywhere else it's ignored, so a late callback or a second
 * tap can't move money. See ADR 0002.
 */
object SendReducer {
    fun reduce(
        model: SendModel,
        event: SendEvent,
    ): Next {
        val step = model.step
        return when (event) {
            is SendEvent.WalletsChanged -> Next(model.copy(wallets = event.wallets).withFundsRechecked())
            is SendEvent.SelectSource -> model.editForm { copy(sourceId = event.id, error = null) }
            is SendEvent.SelectDestination -> model.editForm { copy(destinationId = event.id, error = null) }
            is SendEvent.EditAmount -> model.editForm { copy(amountText = event.text, error = null) }
            SendEvent.Continue -> if (step is SendStep.Editing) review(model, step) else Next(model)
            SendEvent.Edit -> if (step is SendStep.Reviewing) Next(model.copy(step = step.draft.toForm())) else Next(model)
            SendEvent.Confirm -> if (step is SendStep.Reviewing) confirm(model, step.draft) else Next(model)
            is SendEvent.AuthFinished -> if (step is SendStep.AwaitingAuth) authenticated(model, step.draft, event.result) else Next(model)
            is SendEvent.QueueFinished -> if (step is SendStep.Queuing) queued(model, step.draft, event.result) else Next(model)
            is SendEvent.StatusChanged -> if (step is SendStep.Queued) statusChanged(model, step.draft, event.status) else Next(model)
        }
    }

    private fun SendModel.editForm(change: SendStep.Editing.() -> SendStep.Editing): Next {
        val form = step as? SendStep.Editing ?: return Next(this)
        return Next(copy(step = form.change()))
    }

    private fun review(
        model: SendModel,
        form: SendStep.Editing,
    ): Next =
        when (val checked = model.check(form)) {
            null -> {
                Next(model)
            }

            is FormCheck.Ready -> {
                Next(model.copy(step = SendStep.Reviewing(checked.draft)))
            }

            is FormCheck.Refused -> {
                Next(
                    model.copy(step = form.copy(error = checked.error)),
                    // Funds are checked against the balance last pulled, and money may have arrived since.
                    SendEffect.RefreshBalances.takeIf { checked.error == SendError.InsufficientFunds },
                )
            }
        }

    /** Once fresh balances cover the amount, a funds error goes. Moving on to review still takes a tap. */
    private fun SendModel.withFundsRechecked(): SendModel {
        val form = step as? SendStep.Editing
        if (form?.error != SendError.InsufficientFunds) return this
        return if (check(form) is FormCheck.Ready) copy(step = form.copy(error = null)) else this
    }

    private fun confirm(
        model: SendModel,
        draft: TransferDraft,
    ): Next =
        if (draft.needsAuthentication) {
            // The fingerprint gates the outbox write, not the network call: nothing is queued until it succeeds.
            Next(model.copy(step = SendStep.AwaitingAuth(draft)), SendEffect.Authenticate(draft))
        } else {
            queue(model, draft)
        }

    private fun queue(
        model: SendModel,
        draft: TransferDraft,
    ) = Next(model.copy(step = SendStep.Queuing(draft)), SendEffect.Queue(draft))

    private fun authenticated(
        model: SendModel,
        draft: TransferDraft,
        result: AuthResult,
    ): Next =
        when (result) {
            AuthResult.Succeeded -> queue(model, draft)
            AuthResult.Cancelled -> Next(model.copy(step = SendStep.Reviewing(draft)))
            AuthResult.Failed -> Next(model.copy(step = SendStep.Reviewing(draft, AuthProblem.Failed)))
            AuthResult.Unavailable -> Next(model.copy(step = SendStep.Reviewing(draft, AuthProblem.Unavailable)))
        }

    private fun queued(
        model: SendModel,
        draft: TransferDraft,
        result: SendResult,
    ): Next =
        when (result) {
            is SendResult.Queued -> Next(model.copy(step = SendStep.Queued(draft, result.id)), SendEffect.Observe(result.id))
            is SendResult.Refused -> Next(model.copy(step = draft.toForm(result.problem.toSendError())))
        }

    private fun statusChanged(
        model: SendModel,
        draft: TransferDraft,
        status: ActivityStatus?,
    ): Next =
        when (status) {
            ActivityStatus.Settled, ActivityStatus.Posted -> Next(model.copy(step = SendStep.Settled(draft)))
            is ActivityStatus.Failed -> Next(model.copy(step = SendStep.Failed(draft, status.reason)))
            ActivityStatus.Pending, null -> Next(model)
        }

    private fun TransferDraft.toForm(error: SendError? = null) = SendStep.Editing(source.id, destination.id, amount.toPlainString(), error)
}
