package com.paulscode.keyvaluecopy.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.paulscode.keyvaluecopy.App
import java.util.concurrent.TimeUnit

/**
 * Background/periodic sync (plan §7). Retries on transient failure via
 * [Result.retry] (WorkManager applies exponential backoff). Requires network so
 * we don't wake for nothing. Foreground/after-edit syncs go through the
 * repository directly; this covers the offline-queue drain on reconnect.
 */
class SyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as App).container
        if (!container.isPaired) return Result.success()
        return when (container.syncEngine.sync()) {
            is SyncState.Idle -> Result.success()
            is SyncState.Unauthorized -> Result.success() // key revoked; nothing to retry
            else -> Result.retry()
        }
    }

    companion object {
        private const val PERIODIC = "kvc-sync-periodic"

        /** Enqueue a network-gated ~15-min periodic drain (idempotent). */
        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
