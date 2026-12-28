package io.github.efrul.ozersheli.automations

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.engine.Values
import kotlinx.coroutines.CancellationException
import java.time.Instant

/**
 * Where the receivers hand the automation work that needs the engine: building it can take longer than a broadcast is
 * allowed to last, and then the system kills the process with the work half done.
 */
interface AutomationQueue {
    /**
     * Runs automation [id] ([AutomationManager.fire]): its alarm armed for [armedAt] went off, or the [event] it waits
     * for came on the phone.
     */
    suspend fun fire(id: String, armedAt: Instant?, event: Map<String, Any?>? = null)

    /** Arms every automation anew ([AutomationManager.rearmAll]). */
    suspend fun rearmAll()

    /**
     * Runs automation [id]'s steps now, by hand, and notifies what they said ([AutomationManager.runNow]): its
     * shortcut on the home screen was tapped.
     */
    suspend fun runNow(id: String)
}

/**
 * [AutomationQueue] on WorkManager. The work is expedited, so it starts at once and the process is kept while the
 * engine is built and the steps run: an expedited job from Android 12, and before it a short foreground service with
 * a quiet notification ([AutomationNotifications.working]). The runs of one automation and its end go one after the
 * other, as do the re-armings: one that comes while the previous one still runs waits for it rather than being dropped.
 */
class WorkAutomationQueue(private val context: Context) : AutomationQueue {
    override suspend fun fire(id: String, armedAt: Instant?, event: Map<String, Any?>?) = enqueue(
        workOf(id),
        workDataOf(
            AutomationWorker.KEY_ID to id,
            AutomationWorker.KEY_AT to (armedAt?.toEpochMilli() ?: -1L),
            AutomationWorker.KEY_EVENT to event?.let { Values.toJson(it).toString() },
        ),
    )

    override suspend fun rearmAll() = enqueue(REARM, Data.EMPTY)

    override suspend fun runNow(id: String) =
        enqueue(workOf(id), workDataOf(AutomationWorker.KEY_ID to id, AutomationWorker.KEY_MANUAL to true))

    private suspend fun enqueue(name: String, input: Data) {
        val request = OneTimeWorkRequestBuilder<AutomationWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(input)
            .build()
        // Waits until WorkManager has stored the work, so it survives the process ending right after the broadcast.
        WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.APPEND_OR_REPLACE, request).await()
    }

    companion object {
        private const val FIRE = "automations.fire."
        private const val REARM = "automations.rearm"

        /**
         * The unique work that runs [id]. The end of an automation ([AutomationManager.END_ALARM]) is in one row with
         * its runs: of two meetings back to back, the end of the first comes at the moment that the second begins.
         */
        internal fun workOf(id: String): String = FIRE + id.removePrefix(AutomationManager.END_ALARM)
    }
}

/** Runs one automation, or arms them all, for [WorkAutomationQueue]. */
class AutomationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manager = (applicationContext as? OzerApp)?.graph?.automationManager ?: return Result.failure()
        val id = inputData.getString(KEY_ID)
        return try {
            if (id == null) {
                manager.rearmAll()
            } else if (inputData.getBoolean(KEY_MANUAL, false)) {
                manager.runNow(id, notify = true)
            } else {
                manager.fire(
                    id,
                    armedAt = inputData.getLong(KEY_AT, -1).takeIf { it >= 0 }?.let(Instant::ofEpochMilli),
                    event = inputData.getString(KEY_EVENT)?.let(AutomationManager::data),
                )
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The engine did not build or the database failed: try again a little later. A run that was recorded is
            // not run twice, since the automation is then armed for its next time (AutomationManager.fire).
            if (runAttemptCount < RETRIES) Result.retry() else Result.failure()
        }
    }

    /** Before Android 12, expedited work runs in a foreground service, which shows this notification while it runs. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val rearm = inputData.getString(KEY_ID) == null
        return ForegroundInfo(
            AutomationNotifications.WORKING_ID,
            AutomationNotifications.working(applicationContext, rearm),
        )
    }

    companion object {
        const val KEY_ID = "automation_id"
        const val KEY_AT = "armed_at"
        const val KEY_EVENT = "event"

        /** A run by hand, from a shortcut ([AutomationQueue.runNow]), rather than its trigger. */
        const val KEY_MANUAL = "manual"
        private const val RETRIES = 2
    }
}
