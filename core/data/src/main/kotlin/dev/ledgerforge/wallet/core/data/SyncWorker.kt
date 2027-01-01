package dev.ledgerforge.wallet.core.data

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.delay

@HiltWorker
class SyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val synchronizer: WalletSynchronizer,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result =
            when (val result = synchronizer.sync()) {
                SyncResult.Done -> {
                    Result.success()
                }

                is SyncResult.RetryLater -> {
                    val retryAfterSeconds = result.retryAfterSeconds
                    if (retryAfterSeconds != null && retryAfterSeconds > 0) {
                        val waitedSeconds = retryAfterSeconds.coerceAtMost(MAX_RETRY_AFTER_SECONDS)
                        Log.i(TAG, "Ledger Forge asked to retry after $retryAfterSeconds s; waiting $waitedSeconds s")
                        delay(waitedSeconds * 1_000)
                    }
                    Result.retry()
                }
            }

        private companion object {
            const val TAG = "SyncWorker"

            /** Cap so a huge Retry-After cannot pin the worker past WorkManager's running limit. */
            const val MAX_RETRY_AFTER_SECONDS = 300L
        }
    }
