package dev.ledgerforge.wallet.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

@Dao
@Suppress("TooManyFunctions") // Insert, funds check, drain, settle, fail, retry, dismiss, and the duplicate lookup.
interface OutboxDao {
    @Insert
    suspend fun insert(row: OutboxEntity): Long

    /** Null when the account isn't known. */
    @Query(
        """
        SELECT a.balance_minor - COALESCE(
                   (SELECT SUM(o.amount_minor) FROM outbox o
                     WHERE o.source_account_id = a.id AND o.status IN ('PENDING', 'SETTLED')),
                   0
               )
          FROM accounts a
         WHERE a.id = :accountId
        """,
    )
    suspend fun availableMinor(accountId: String): Long?

    /**
     * Queues [row] only if the amount is positive and the available balance covers it. The check
     * and the insert are one transaction, so two sends at once can't both spend the same money.
     */
    @Transaction
    suspend fun enqueueIfFunded(row: OutboxEntity): Boolean {
        if (row.amountMinor <= 0) return false
        val available = availableMinor(row.sourceAccountId) ?: return false
        if (available < row.amountMinor) return false
        insert(row)
        return true
    }

    /** The oldest pending row, skipping sources whose head row is waiting on a retry. */
    @Query(
        """
        SELECT * FROM outbox
         WHERE status = 'PENDING' AND source_account_id NOT IN (:blockedSources)
         ORDER BY seq
         LIMIT 1
        """,
    )
    suspend fun nextPending(blockedSources: Collection<String> = emptyList()): OutboxEntity?

    @Query("UPDATE outbox SET status = 'SETTLED', transfer_id = :transferId WHERE seq = :seq AND status = 'PENDING'")
    suspend fun markSettled(
        seq: Long,
        transferId: String,
    )

    @Query(
        """
        UPDATE outbox
           SET status = 'FAILED', failure_http_status = :httpStatus, failure_detail = :detail
         WHERE seq = :seq AND status = 'PENDING'
        """,
    )
    suspend fun markFailed(
        seq: Long,
        httpStatus: Int,
        detail: String?,
    )

    @Query("SELECT seq FROM outbox WHERE source_account_id = :accountId AND status = 'SETTLED'")
    suspend fun settledSeqs(accountId: String): List<Long>

    @Query("SELECT * FROM outbox WHERE seq = :seq")
    suspend fun get(seq: Long): OutboxEntity?

    /** Records one unanswered attempt. Settled and failed rows are left alone. */
    @Query(
        """
        UPDATE outbox
           SET attempt_count = attempt_count + 1,
               last_attempt_at_epoch_ms = :nowMs,
               last_error = :error
         WHERE seq = :seq AND status = 'PENDING'
        """,
    )
    suspend fun recordAttempt(
        seq: Long,
        nowMs: Long,
        error: String,
    )

    /** Age of the oldest pending row for [accountId], or null when that wallet has none. */
    @Query(
        """
        SELECT MIN(created_at_epoch_ms) FROM outbox
         WHERE source_account_id = :accountId AND status = 'PENDING'
        """,
    )
    suspend fun oldestPendingCreatedAt(accountId: String): Long?

    @Query("SELECT * FROM outbox WHERE idempotency_key = :key")
    suspend fun getByKey(key: String): OutboxEntity?

    /**
     * True when a live transfer with the same parties, amount and currency was queued at or after
     * [sinceEpochMs]. Failed and dismissed rows are ignored: no money moved, so a retry is not a
     * second payment.
     */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM outbox
             WHERE source_account_id = :sourceAccountId
               AND destination_account_id = :destinationAccountId
               AND amount_minor = :amountMinor
               AND currency_code = :currencyCode
               AND created_at_epoch_ms >= :sinceEpochMs
               AND status IN ('PENDING', 'SETTLED', 'RECONCILED')
        )
        """,
    )
    suspend fun findRecentSame(
        sourceAccountId: String,
        destinationAccountId: String,
        amountMinor: Long,
        currencyCode: String,
        sinceEpochMs: Long,
    ): Boolean

    /**
     * Queues a failed row's request again as a new row under [newKey], and dismisses the failed
     * row, in one transaction. Only a failed row can be retried, so a double tap retries once.
     */
    @Transaction
    suspend fun retryFailed(
        failedKey: String,
        newKey: String,
        createdAtEpochMs: Long,
    ): RetryOutcome {
        val failed = getByKey(failedKey)
        if (failed == null || failed.status != OutboxStatus.FAILED) return RetryOutcome.NOTHING_TO_RETRY
        val retry =
            OutboxEntity(
                idempotencyKey = newKey,
                sourceAccountId = failed.sourceAccountId,
                destinationAccountId = failed.destinationAccountId,
                amountMinor = failed.amountMinor,
                currencyCode = failed.currencyCode,
                createdAtEpochMs = createdAtEpochMs,
            )
        if (!enqueueIfFunded(retry)) return RetryOutcome.INSUFFICIENT_FUNDS
        dismissFailed(failedKey)
        return RetryOutcome.QUEUED
    }

    /** Dismisses [key] if it failed. Any other row is left alone. */
    @Query("UPDATE outbox SET status = 'DISMISSED' WHERE idempotency_key = :key AND status = 'FAILED'")
    suspend fun dismissFailed(key: String)
}
