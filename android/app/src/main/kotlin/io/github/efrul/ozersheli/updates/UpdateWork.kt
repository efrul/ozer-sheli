package io.github.efrul.ozersheli.updates

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import java.util.concurrent.TimeUnit

/** The daily check, and the download that waited for Wi-Fi ([UpdateManager.runScheduled]). */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as? OzerApp)?.graph ?: return Result.failure()
        val downloadOnly = inputData.getBoolean(KEY_DOWNLOAD_ONLY, false)
        return if (graph.updates.runScheduled(downloadOnly)) Result.success() else Result.retry()
    }

    companion object {
        const val KEY_DOWNLOAD_ONLY = "download_only"
    }
}

/**
 * [UpdateScheduler] on WorkManager: one daily check on any network (docs/platform/updates.md §4), and a one-time
 * download that waits for an unmetered network when "Wi-Fi only" held it back. [UpdateMode.OFF] cancels both.
 */
class WorkUpdateScheduler(private val context: Context) : UpdateScheduler {
    override fun schedule(mode: UpdateMode) {
        val work = WorkManager.getInstance(context)
        if (mode == UpdateMode.OFF) {
            work.cancelUniqueWork(DAILY)
            work.cancelUniqueWork(DOWNLOAD)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // KEEP: the worker reads the mode when it runs, so switching between "automatic" and "ask" needs nothing.
        work.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun downloadWhenUnmetered() {
        val request = OneTimeWorkRequestBuilder<UpdateCheckWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setInputData(workDataOf(UpdateCheckWorker.KEY_DOWNLOAD_ONLY to true))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(DOWNLOAD, ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val DAILY = "updates.daily"
        const val DOWNLOAD = "updates.download"
    }
}
