package dev.ledgerforge.wallet.core.database

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class OutboxDaoTest {
    private lateinit var database: ForgeDatabase
    private val outbox get() = database.outboxDao()

    @Before
    fun setUp() =
        runTest {
            database = inMemoryDatabase()
            database.accountDao().upsert(account("alice", balanceMinor = 1_000))
            database.accountDao().upsert(account("carol", balanceMinor = 1_000))
        }

    @After
    fun tearDown() = database.close()

    @Test
    fun `queues a transfer the available balance covers`() =
        runTest {
            assertTrue(outbox.enqueueIfFunded(transfer("k1", amountMinor = 400)))

            assertEquals(600, outbox.availableMinor("alice"))
        }

    @Test
    fun `refuses a transfer that pending debits leave uncovered`() =
        runTest {
            assertTrue(outbox.enqueueIfFunded(transfer("k1", amountMinor = 700)))

            assertFalse(outbox.enqueueIfFunded(transfer("k2", amountMinor = 400)))

            assertEquals(300, outbox.availableMinor("alice"))
            assertEquals("k1", outbox.nextPending()?.idempotencyKey)
        }

    @Test
    fun `allows spending exactly the available amount`() =
        runTest {
            assertTrue(outbox.enqueueIfFunded(transfer("k1", amountMinor = 1_000)))

            assertEquals(0, outbox.availableMinor("alice"))
        }

    @Test
    fun `refuses a transfer from an unknown account`() =
        runTest {
            assertFalse(outbox.enqueueIfFunded(transfer("k1", source = "ghost")))
            assertNull(outbox.availableMinor("ghost"))
        }

    @Test
    fun `an unknown source is distinct from a short balance`() =
        runTest {
            assertEquals(EnqueueOutcome.UNKNOWN_ACCOUNT, outbox.enqueue(transfer("ghost", source = "ghost")))
            assertEquals(EnqueueOutcome.INSUFFICIENT_FUNDS, outbox.enqueue(transfer("short", amountMinor = 1_001)))
            assertEquals(EnqueueOutcome.QUEUED, outbox.enqueue(transfer("ok", amountMinor = 400)))

            assertEquals("ok", outbox.nextPending()?.idempotencyKey)
            assertEquals(600, outbox.availableMinor("alice"))
        }

    @Test
    fun `refuses a zero amount and leaves the available balance unchanged`() =
        runTest {
            assertFalse(outbox.enqueueIfFunded(transfer("k1", amountMinor = 0)))

            assertEquals(1_000, outbox.availableMinor("alice"))
            assertNull(outbox.nextPending())
        }

    @Test
    fun `refuses a negative amount and does not raise the available balance`() =
        runTest {
            assertFalse(outbox.enqueueIfFunded(transfer("k1", amountMinor = -50)))

            assertEquals(1_000, outbox.availableMinor("alice"))
            assertNull(outbox.nextPending())
        }

    @Test
    fun `settled rows keep reducing the available balance until reconciled`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1", amountMinor = 400))
            val seq = outbox.nextPending()!!.seq

            outbox.markSettled(seq, "transfer-1")
            assertEquals(600, outbox.availableMinor("alice"))

            // The next pull stores a balance that includes the debit.
            database.syncDao().applySnapshot("alice", balanceMinor = 600, lines = emptyList(), settledSeqs = listOf(seq))
            assertEquals(600, outbox.availableMinor("alice"))
        }

    @Test
    fun `failed rows give the money back`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1", amountMinor = 400))

            outbox.markFailed(outbox.nextPending()!!.seq, httpStatus = 422, detail = "insufficient funds")

            assertEquals(1_000, outbox.availableMinor("alice"))
            assertNull(outbox.nextPending())
        }

    @Test
    fun `next pending is the oldest row`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1", createdAt = 5_000))
            outbox.enqueueIfFunded(transfer("k2", createdAt = 1_000))

            assertEquals("k1", outbox.nextPending()?.idempotencyKey)

            outbox.markSettled(outbox.nextPending()!!.seq, "transfer-1")
            assertEquals("k2", outbox.nextPending()?.idempotencyKey)
        }

    @Test
    fun `next pending skips blocked sources`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1", source = "alice"))
            outbox.enqueueIfFunded(transfer("k2", source = "carol"))

            assertEquals("k2", outbox.nextPending(blockedSources = listOf("alice"))?.idempotencyKey)
            assertNull(outbox.nextPending(blockedSources = listOf("alice", "carol")))
        }

    @Test
    fun `only pending rows can settle or fail`() =
        runTest {
            outbox.enqueueIfFunded(transfer("settled"))
            val settled = outbox.nextPending()!!.seq
            outbox.markSettled(settled, "transfer-1")
            outbox.enqueueIfFunded(transfer("failed"))
            val failed = outbox.nextPending()!!.seq
            outbox.markFailed(failed, httpStatus = 422, detail = null)

            outbox.markFailed(settled, httpStatus = 500, detail = "late failure")
            outbox.markSettled(failed, "transfer-2")

            assertEquals(OutboxStatus.SETTLED, outbox.get(settled)?.status)
            assertEquals("transfer-1", outbox.get(settled)?.transferId)
            assertEquals(OutboxStatus.FAILED, outbox.get(failed)?.status)
            assertNull(outbox.get(failed)?.transferId)
        }

    @Test
    fun `settling keeps the key and the request exactly as queued`() =
        runTest {
            val queued = transfer("k1", amountMinor = 250, createdAt = 42)
            outbox.enqueueIfFunded(queued)
            val seq = outbox.nextPending()!!.seq

            outbox.markSettled(seq, "transfer-1")

            val expected = queued.copy(seq = seq, status = OutboxStatus.SETTLED, transferId = "transfer-1")
            assertEquals(expected, outbox.get(seq))
        }

    @Test
    fun `settled seqs are per account and exclude other statuses`() =
        runTest {
            outbox.enqueueIfFunded(transfer("a1", source = "alice"))
            val aliceSettled = outbox.nextPending()!!.seq
            outbox.markSettled(aliceSettled, "t1")
            outbox.enqueueIfFunded(transfer("a2", source = "alice"))
            outbox.enqueueIfFunded(transfer("c1", source = "carol"))
            val pendingAlice = outbox.nextPending()!!.seq
            val carol = outbox.nextPending(blockedSources = listOf("alice"))!!.seq
            outbox.markSettled(carol, "t2")

            assertEquals(listOf(aliceSettled), outbox.settledSeqs("alice"))
            assertEquals(listOf(carol), outbox.settledSeqs("carol"))
            assertEquals(OutboxStatus.PENDING, outbox.get(pendingAlice)?.status)
        }

    @Test
    fun `an idempotency key can only be queued once`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1"))

            assertFailsWith<SQLiteConstraintException> { outbox.enqueueIfFunded(transfer("k1")) }
        }

    private suspend fun failedRow(
        key: String = "failed",
        amountMinor: Long = 400,
    ) {
        outbox.enqueueIfFunded(transfer(key, amountMinor = amountMinor))
        outbox.markFailed(outbox.getByKey(key)!!.seq, httpStatus = 404, detail = "Account bob was not found")
    }

    @Test
    fun `retrying a failed row queues its request again under a new key`() =
        runTest {
            failedRow(amountMinor = 400)

            assertEquals(RetryOutcome.QUEUED, outbox.retryFailed("failed", newKey = "retry-1", createdAtEpochMs = 9_000))

            val retry = outbox.getByKey("retry-1")!!
            assertEquals(OutboxStatus.PENDING, retry.status)
            assertEquals(
                listOf<Any>("alice", "bob", 400L, "SEK", 9_000L),
                listOf(retry.sourceAccountId, retry.destinationAccountId, retry.amountMinor, retry.currencyCode, retry.createdAtEpochMs),
            )
            assertNull(retry.transferId)
            assertNull(retry.failureHttpStatus)
            assertEquals(OutboxStatus.DISMISSED, outbox.getByKey("failed")?.status)
            assertEquals(600, outbox.availableMinor("alice"))
        }

    @Test
    fun `a retry the available balance no longer covers is refused and the failed row stays`() =
        runTest {
            failedRow(amountMinor = 400)
            outbox.enqueueIfFunded(transfer("spent-meanwhile", amountMinor = 700))

            assertEquals(RetryOutcome.INSUFFICIENT_FUNDS, outbox.retryFailed("failed", "retry-1", 9_000))

            assertNull(outbox.getByKey("retry-1"))
            assertEquals(OutboxStatus.FAILED, outbox.getByKey("failed")?.status)
        }

    @Test
    fun `only a failed row can be retried, so a double tap retries once`() =
        runTest {
            failedRow()
            outbox.enqueueIfFunded(transfer("pending"))

            assertEquals(RetryOutcome.QUEUED, outbox.retryFailed("failed", "retry-1", 9_000))
            assertEquals(RetryOutcome.NOTHING_TO_RETRY, outbox.retryFailed("failed", "retry-2", 9_001))
            assertEquals(RetryOutcome.NOTHING_TO_RETRY, outbox.retryFailed("pending", "retry-3", 9_002))
            assertEquals(RetryOutcome.NOTHING_TO_RETRY, outbox.retryFailed("missing", "retry-4", 9_003))

            listOf("retry-2", "retry-3", "retry-4").forEach { assertNull(outbox.getByKey(it), it) }
        }

    @Test
    fun `dismissing only touches a failed row`() =
        runTest {
            failedRow()
            outbox.enqueueIfFunded(transfer("pending"))

            outbox.dismissFailed("failed")
            outbox.dismissFailed("pending")

            assertEquals(OutboxStatus.DISMISSED, outbox.getByKey("failed")?.status)
            assertEquals(OutboxStatus.PENDING, outbox.getByKey("pending")?.status)
        }

    @Test
    fun `findRecentSame matches the same parties, amount and currency inside the window`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1", amountMinor = 400, createdAt = 5_000))

            assertTrue(outbox.findRecentSame("alice", "bob", 400, "SEK", sinceEpochMs = 5_000))
            assertTrue(outbox.findRecentSame("alice", "bob", 400, "SEK", sinceEpochMs = 4_999))
            assertFalse(outbox.findRecentSame("alice", "bob", 400, "SEK", sinceEpochMs = 5_001))
        }

    @Test
    fun `findRecentSame ignores a different amount, recipient, source or currency`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1", amountMinor = 400, createdAt = 5_000))

            assertFalse(outbox.findRecentSame("alice", "bob", 401, "SEK", sinceEpochMs = 0))
            assertFalse(outbox.findRecentSame("alice", "carol", 400, "SEK", sinceEpochMs = 0))
            assertFalse(outbox.findRecentSame("carol", "bob", 400, "SEK", sinceEpochMs = 0))
            assertFalse(outbox.findRecentSame("alice", "bob", 400, "EUR", sinceEpochMs = 0))
        }

    @Test
    fun `findRecentSame ignores failed and dismissed rows`() =
        runTest {
            failedRow(amountMinor = 400)
            assertFalse(outbox.findRecentSame("alice", "bob", 400, "SEK", sinceEpochMs = 0))

            outbox.dismissFailed("failed")
            assertFalse(outbox.findRecentSame("alice", "bob", 400, "SEK", sinceEpochMs = 0))
        }

    @Test
    fun `recordAttempt updates a pending row and leaves settled and failed rows alone`() =
        runTest {
            outbox.enqueueIfFunded(transfer("pending"))
            val pending = outbox.nextPending()!!.seq
            outbox.recordAttempt(pending, nowMs = 9_000, error = "HTTP_503")
            val afterPending = outbox.get(pending)!!
            assertEquals(1, afterPending.attemptCount)
            assertEquals(9_000, afterPending.lastAttemptAtEpochMs)
            assertEquals("HTTP_503", afterPending.lastError)

            outbox.markSettled(pending, "transfer-1")
            outbox.recordAttempt(pending, nowMs = 10_000, error = "NETWORK")
            val settled = outbox.get(pending)!!
            assertEquals(1, settled.attemptCount)
            assertEquals(9_000, settled.lastAttemptAtEpochMs)
            assertEquals("HTTP_503", settled.lastError)

            outbox.enqueueIfFunded(transfer("failed"))
            val failed = outbox.nextPending()!!.seq
            outbox.recordAttempt(failed, nowMs = 8_000, error = "HTTP_401")
            outbox.markFailed(failed, httpStatus = 422, detail = null)
            outbox.recordAttempt(failed, nowMs = 11_000, error = "NETWORK")
            val failedRow = outbox.get(failed)!!
            assertEquals(1, failedRow.attemptCount)
            assertEquals(8_000, failedRow.lastAttemptAtEpochMs)
            assertEquals("HTTP_401", failedRow.lastError)
        }

    @Test
    fun `findRecentSame still matches a settled transfer`() =
        runTest {
            outbox.enqueueIfFunded(transfer("k1", amountMinor = 400, createdAt = 5_000))
            outbox.markSettled(outbox.nextPending()!!.seq, "transfer-1")

            assertTrue(outbox.findRecentSame("alice", "bob", 400, "SEK", sinceEpochMs = 5_000))
        }

    @Test
    fun `queued total ignores failed and dismissed rows and rows older than the window`() =
        runTest {
            outbox.enqueueIfFunded(transfer("old", amountMinor = 100, createdAt = 1_000))
            outbox.enqueueIfFunded(transfer("live", amountMinor = 200, createdAt = 5_000))
            failedRow(key = "failed", amountMinor = 300)
            outbox.enqueueIfFunded(transfer("gone", amountMinor = 50, createdAt = 6_000))
            outbox.markFailed(outbox.getByKey("gone")!!.seq, httpStatus = 422, detail = null)
            outbox.dismissFailed("gone")

            assertEquals(200, outbox.queuedTotalSince("alice", "SEK", sinceEpochMs = 5_000))
        }

    @Test
    fun `enqueue refuses a transfer over the per-transfer cap and stores nothing`() =
        runTest {
            assertEquals(
                EnqueueOutcome.EXCEEDS_TRANSFER_LIMIT,
                outbox.enqueue(
                    transfer("k1", amountMinor = 501),
                    perTransferMinor = 500,
                    rollingWindowMinor = 10_000,
                    windowStartEpochMs = 0,
                ),
            )
            assertNull(outbox.nextPending())
            assertEquals(1_000, outbox.availableMinor("alice"))
        }

    @Test
    fun `enqueue refuses a second transfer that passes the rolling limit`() =
        runTest {
            assertEquals(
                EnqueueOutcome.QUEUED,
                outbox.enqueue(
                    transfer("k1", amountMinor = 400, createdAt = 5_000),
                    perTransferMinor = 500,
                    rollingWindowMinor = 600,
                    windowStartEpochMs = 0,
                ),
            )
            assertEquals(
                EnqueueOutcome.EXCEEDS_DAILY_LIMIT,
                outbox.enqueue(
                    transfer("k2", amountMinor = 300, createdAt = 6_000),
                    perTransferMinor = 500,
                    rollingWindowMinor = 600,
                    windowStartEpochMs = 0,
                ),
            )
            assertEquals("k1", outbox.nextPending()?.idempotencyKey)
            assertEquals(600, outbox.availableMinor("alice"))
        }

    @Test
    fun `a payment already waiting is kept when a later send is refused by the limits`() =
        runTest {
            outbox.insert(transfer("waiting", amountMinor = 100, createdAt = 1_000))

            assertEquals(
                EnqueueOutcome.EXCEEDS_TRANSFER_LIMIT,
                outbox.enqueue(
                    transfer("k2", amountMinor = 501),
                    perTransferMinor = 500,
                    rollingWindowMinor = 10_000,
                    windowStartEpochMs = 0,
                ),
            )
            assertEquals("waiting", outbox.getByKey("waiting")?.idempotencyKey)
            assertEquals(OutboxStatus.PENDING, outbox.getByKey("waiting")?.status)
        }
}
