package app.homeboxdroid.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.homeboxdroid.HomeboxApp
import java.util.concurrent.TimeUnit

/**
 * Uploads queued creates/edits/photos. No network constraint is set on purpose: a LAN-only
 * Wi-Fi network without internet is not "validated", so a CONNECTED constraint would never fire.
 * Unreachable server -> IOException -> WorkManager retries with backoff.
 */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HomeboxApp
        if (!app.session.current.loggedIn) return Result.success()
        return app.repository.syncPending()
    }

    companion object {
        fun enqueue(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("homebox-sync", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}
