package com.trnzdeus.reed.audio.sync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.trnzdeus.reed.ReedApplication

/**
 * The background work that prepares the rest of every book's chapters (Step 30), with WorkManager: Android runs it
 * when the battery isn't low, keeps it going after Reed is closed, and starts it again later if it had to stop.
 * It only lends [SyncQueue] its time: the queue decides the order and saves every chapter as soon as it's done.
 */
class PrepareSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val queue = (applicationContext as ReedApplication).syncQueue
        Log.i(TAG, "Background sync started")
        try {
            queue.prepareAhead()
        } finally {
            Log.i(TAG, if (isStopped) "Background sync paused by Android (it will carry on later)" else "Background sync: nothing left")
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "PrepareSyncWorker"
        const val NAME = "prepare-sync"

        /**
         * Asks Android to run the background sync (after an import, when Reed starts, when a book opens). Asking while
         * it's already queued or running does nothing (KEEP); the running work picks up new books by itself.
         */
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<PrepareSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
