package dev.ledgerforge.wallet.core.data

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class WorkManagerSyncRequester
    @Inject
    constructor(
        private val workManager: WorkManager,
    ) : SyncRequester {
        /**
         * Guarantees a run that starts after this call, so a row queued just before it can't be
         * stranded. A run that hasn't started will see it, so nothing more is needed. A run in
         * progress may already have finished reading the outbox, so one more goes behind it.
         */
        override suspend fun requestSync() {
            val infos = workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first()
            val aRunHasNotStarted = infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
            if (!aRunHasNotStarted) {
                workManager.enqueueUniqueWork(SYNC_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, syncRequest())
            }
        }

        /** Cancelling a run mid-request is safe: the row stays pending and the new run replays its key. */
        override suspend fun syncNow() {
            enqueueNow()
        }

        /**
         * Waits on the run that will refresh balances, not on a later one, and reads it only once
         * it is stored. A run already sending a payment is awaited, not replaced: cancelling it
         * would cut that send short. A run that ends in a retry goes back to ENQUEUED with a
         * backoff, so it counts as not refreshed, like a failed enqueue, a failure, a run that
         * disappears, or the timeout.
         */
        override suspend fun refreshBalances(): Boolean {
            val end =
                withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                    val infos = workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first()
                    val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
                    val workId =
                        if (running != null) {
                            running.id
                        } else {
                            val request = syncRequest()
                            val enqueue =
                                workManager.enqueueUniqueWork(SYNC_WORK, ExistingWorkPolicy.REPLACE, request)
                            if (!enqueue.isStored()) return@withTimeoutOrNull null
                            request.id
                        }
                    workManager.getWorkInfoByIdFlow(workId).awaitEndOfRun { info ->
                        info.state.isFinished || (info.state == WorkInfo.State.ENQUEUED && info.runAttemptCount > 0)
                    }
                }
            return end?.state == WorkInfo.State.SUCCEEDED
        }

        private fun enqueueNow(): UUID {
            val request = syncRequest()
            workManager.enqueueUniqueWork(SYNC_WORK, ExistingWorkPolicy.REPLACE, request)
            return request.id
        }

        /** True once the run is in WorkManager's database; false when the enqueue failed. */
        private suspend fun Operation.isStored(): Boolean =
            try {
                await()
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (ignored: Exception) {
                false
            }

        private fun syncRequest(): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()

        companion object {
            const val SYNC_WORK = "wallet-sync"
            private const val BACKOFF_SECONDS = 10L

            /** How long a refused send waits for fresh balances before it gives up for this tap. */
            const val REFRESH_TIMEOUT_MS = 5_000L
        }
    }
