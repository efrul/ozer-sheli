package io.github.efrul.ozersheli.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import java.time.Clock

/**
 * Arms reminders with AlarmManager (docs/platform/assistant.md §4). Exact alarms when allowed (`USE_EXACT_ALARM` /
 * `SCHEDULE_EXACT_ALARM`), otherwise inexact ones that still fire in Doze. A reminder in the past fires right away.
 */
class ReminderScheduler(private val context: Context, private val clock: Clock) {
    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    fun schedule(reminder: Reminder) {
        if (reminder.done) {
            cancel(reminder.id)
            return
        }
        val at = maxOf(reminder.triggerAt, clock.millis() + 1_000)
        val operation = pendingIntent(reminder.id)
        try {
            if (canScheduleExact()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            }
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
        }
    }

    fun cancel(id: Long) {
        alarms.cancel(pendingIntent(id))
    }

    /** After boot, an app update or a clock change: arm every pending reminder again. */
    suspend fun rescheduleAll(reminders: RemindersRepository) {
        reminders.pendingNow().forEach { schedule(it) }
    }

    private fun pendingIntent(id: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        id.toInt(),
        ReminderReceiver.intent(context, ReminderReceiver.ACTION_FIRE, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        fun reminderUri(id: Long): Uri = "ozer://reminder/$id".toUri()

        internal fun Intent.forReminder(id: Long): Intent = setData(reminderUri(id)).putExtra(
            ReminderReceiver.EXTRA_ID,
            id,
        )
    }
}
