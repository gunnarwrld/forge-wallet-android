package dev.ledgerforge.wallet.core.domain.usecase

import dev.ledgerforge.wallet.core.domain.model.QueueResult
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.model.TransferProblem
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.domain.model.checkTransfer
import dev.ledgerforge.wallet.core.money.Money
import javax.inject.Inject

sealed interface SendResult {
    /** On the device and on its way. [id] follows it through the outbox. */
    data class Queued(
        val id: String,
    ) : SendResult

    data class Refused(
        val problem: TransferProblem,
    ) : SendResult
}

/** Validates a send, queues it on the device and asks for a sync. It never touches the network itself. */
class SendMoney
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sync: SyncRequester,
    ) {
        suspend operator fun invoke(
            source: Wallet,
            destination: Wallet,
            amount: Money,
        ): SendResult {
            checkTransfer(source, destination, amount)?.let { return refused(it) }
            return when (val queued = repository.queueTransfer(source.id, destination.id, amount)) {
                is QueueResult.Queued -> {
                    sync.requestSync()
                    SendResult.Queued(queued.id)
                }

                QueueResult.InsufficientFunds -> {
                    refused(TransferProblem.InsufficientFunds)
                }
            }
        }

        /**
         * Funds are checked against the balance last pulled, and money may have arrived since, so a
         * funds refusal refreshes it for the next try. No other refusal depends on the balance.
         */
        private suspend fun refused(problem: TransferProblem): SendResult {
            if (problem == TransferProblem.InsufficientFunds) sync.syncNow()
            return SendResult.Refused(problem)
        }
    }
