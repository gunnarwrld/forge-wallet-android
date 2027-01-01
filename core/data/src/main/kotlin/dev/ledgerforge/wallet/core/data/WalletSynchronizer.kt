package dev.ledgerforge.wallet.core.data

import android.util.Log
import dev.ledgerforge.wallet.core.database.AccountDao
import dev.ledgerforge.wallet.core.database.OutboxDao
import dev.ledgerforge.wallet.core.database.OutboxEntity
import dev.ledgerforge.wallet.core.database.StatementLineEntity
import dev.ledgerforge.wallet.core.database.SyncDao
import dev.ledgerforge.wallet.core.network.LedgerClient
import dev.ledgerforge.wallet.core.network.SnapshotOutcome
import dev.ledgerforge.wallet.core.network.StatementLineDto
import dev.ledgerforge.wallet.core.network.TransferOutcome
import dev.ledgerforge.wallet.core.network.TransferRequestDto
import java.net.HttpURLConnection.HTTP_CONFLICT
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

sealed interface SyncResult {
    data object Done : SyncResult

    /** Something couldn't be confirmed. Run again later: the outbox makes that safe. */
    data class RetryLater(
        val retryAfterSeconds: Long? = null,
    ) : SyncResult
}

/** One sync: push the outbox, then pull every wallet. See ADR 0001. */
class WalletSynchronizer
    @Inject
    constructor(
        private val ledger: LedgerClient,
        private val accounts: AccountDao,
        private val outbox: OutboxDao,
        private val syncDao: SyncDao,
        private val clock: Clock,
    ) {
        /**
         * Push goes first, so a row whose response was lost gets its receipt before its debit can
         * show up in a pulled balance. A wallet with a row still unanswered isn't pulled at all:
         * the debit may already be on the ledger, and that balance minus the pending row would
         * count it twice.
         */
        suspend fun sync(): SyncResult {
            val push = push()
            val pulled = pull(accounts.ids() - push.unanswered)
            return if (push.unanswered.isEmpty() && pulled) {
                SyncResult.Done
            } else {
                SyncResult.RetryLater(push.retryAfterSeconds)
            }
        }

        /** Returns the wallets with a row still waiting on an answer. */
        private suspend fun push(): PushResult {
            val unanswered = mutableSetOf<String>()
            var retryAfterSeconds: Long? = null
            while (true) {
                // One row at a time, so a transfer queued during this loop goes out in this run.
                val row = outbox.nextPending(unanswered) ?: break
                when (val outcome = ledger.submitTransfer(row.idempotencyKey, row.toRequest())) {
                    is TransferOutcome.Settled -> {
                        outbox.markSettled(row.seq, outcome.transferId)
                    }

                    is TransferOutcome.Rejected -> {
                        reject(row, outcome)
                    }

                    is TransferOutcome.RetryLater -> {
                        // Later rows from this wallet wait, so its transfers post in the order they were sent.
                        outbox.recordAttempt(row.seq, clock.millis(), outcome.reason)
                        unanswered += row.sourceAccountId
                        retryAfterSeconds = maxRetryAfter(retryAfterSeconds, outcome.retryAfterSeconds)
                    }
                }
            }
            return PushResult(unanswered, retryAfterSeconds)
        }

        private suspend fun reject(
            row: OutboxEntity,
            rejection: TransferOutcome.Rejected,
        ) {
            if (rejection.httpStatus == HTTP_CONFLICT) {
                // A row's body never changes, so the same key with a different body is a bug here.
                Log.e(TAG, "Idempotency conflict on outbox row ${row.seq}: the outbox invariant is broken")
            }
            outbox.markFailed(row.seq, rejection.httpStatus, rejection.detail)
        }

        /** Returns false if any wallet couldn't be refreshed. A failure doesn't stop the others. */
        private suspend fun pull(accountIds: List<String>): Boolean = accountIds.map { pull(it) }.all { it }

        private suspend fun pull(accountId: String): Boolean {
            // Read these before fetching: each got its 201 before the balance below was read, so
            // that balance includes its debit, however the statement looks.
            val settled = outbox.settledSeqs(accountId)
            return when (val snapshot = ledger.fetchSnapshot(accountId)) {
                is SnapshotOutcome.Fetched -> {
                    syncDao.applySnapshot(
                        accountId = accountId,
                        balanceMinor = snapshot.account.balanceMinor,
                        lines = snapshot.statement.map { it.toEntity(accountId) },
                        settledSeqs = settled,
                    )
                    true
                }

                SnapshotOutcome.AccountGone -> {
                    Log.w(TAG, "Ledger Forge no longer knows a local wallet")
                    true
                }

                SnapshotOutcome.RetryLater -> {
                    false
                }
            }
        }

        private fun OutboxEntity.toRequest() = TransferRequestDto(sourceAccountId, destinationAccountId, amountMinor, currencyCode)

        private fun StatementLineDto.toEntity(accountId: String) =
            StatementLineEntity(
                accountId = accountId,
                journalEntryId = journalEntryId,
                entryType = entryType,
                referenceId = referenceId,
                signedAmountMinor = signedAmountMinor,
                currencyCode = currencyCode,
                postedAtEpochMs = Instant.parse(postedAt).toEpochMilli(),
            )

        private data class PushResult(
            val unanswered: Set<String>,
            val retryAfterSeconds: Long?,
        )

        private companion object {
            const val TAG = "WalletSynchronizer"

            fun maxRetryAfter(
                current: Long?,
                next: Long?,
            ): Long? =
                when {
                    next == null -> current
                    current == null -> next
                    else -> maxOf(current, next)
                }
        }
    }
