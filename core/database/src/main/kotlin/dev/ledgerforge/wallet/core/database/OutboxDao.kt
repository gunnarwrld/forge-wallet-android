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
     * An unknown source is [EnqueueOutcome.UNKNOWN_ACCOUNT], not a funds refusal.
     */
    @Transaction
    suspend fun enqueue(
        row: OutboxEntity,
        perTransferMinor: Long = Long.MAX_VALUE,
        rollingWindowMinor: Long = Long.MAX_VALUE,
        windowStartEpochMs: Long = 0,
    ): EnqueueOutcome {
        if (row.amountMinor <= 0) return EnqueueOutcome.AMOUNT_NOT_POSITIVE
        val available = availableMinor(row.sourceAccountId) ?: return EnqueueOutcome.UNKNOWN_ACCOUNT
        if (available < row.amountMinor) return EnqueueOutcome.INSUFFICIENT_FUNDS
        if (row.amountMinor > perTransferMinor) return EnqueueOutcome.EXCEEDS_TRANSFER_LIMIT
        val already = queuedTotalSince(row.sourceAccountId, row.currencyCode, windowStartEpochMs)
        if (Math.addExact(already, row.amountMinor) > rollingWindowMinor) return EnqueueOutcome.EXCEEDS_DAILY_LIMIT
        insert(row)
        return EnqueueOutcome.QUEUED
    }

    /**
     * Sum of live transfers for [accountId] in [currencyCode] queued at or after [sinceEpochMs].
     * Failed and dismissed rows are ignored: no money moved.
     */
    @Query(
        """
        SELECT COALESCE(SUM(amount_minor), 0) FROM outbox
         WHERE source_account_id = :accountId
           AND currency_code = :currencyCode
           AND created_at_epoch_ms >= :sinceEpochMs
           AND status NOT IN ('FAILED', 'DISMISSED')
        """,
    )
    suspend fun queuedTotalSince(
        accountId: String,
        currencyCode: String,
        sinceEpochMs: Long,
    ): Long

    /** True when [enqueue] stored [row]. */
    suspend fun enqueueIfFunded(row: OutboxEntity): Boolean = enqueue(row) == EnqueueOutcome.QUEUED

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
        perTransferMinor: Long = Long.MAX_VALUE,
        rollingWindowMinor: Long = Long.MAX_VALUE,
        windowStartEpochMs: Long = 0,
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
        when (enqueue(retry, perTransferMinor, rollingWindowMinor, windowStartEpochMs)) {
            EnqueueOutcome.QUEUED -> {
                dismissFailed(failedKey)
                return RetryOutcome.QUEUED
            }

            EnqueueOutcome.UNKNOWN_ACCOUNT -> {
                return RetryOutcome.UNKNOWN_ACCOUNT
            }

            EnqueueOutcome.EXCEEDS_TRANSFER_LIMIT -> {
                return RetryOutcome.EXCEEDS_TRANSFER_LIMIT
            }

            EnqueueOutcome.EXCEEDS_DAILY_LIMIT -> {
                return RetryOutcome.EXCEEDS_DAILY_LIMIT
            }

            EnqueueOutcome.INSUFFICIENT_FUNDS, EnqueueOutcome.AMOUNT_NOT_POSITIVE -> {
                return RetryOutcome.INSUFFICIENT_FUNDS
            }
        }
    }

    /** Dismisses [key] if it failed. Any other row is left alone. */
    @Query("UPDATE outbox SET status = 'DISMISSED' WHERE idempotency_key = :key AND status = 'FAILED'")
    suspend fun dismissFailed(key: String)
}
