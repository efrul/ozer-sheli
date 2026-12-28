package io.github.efrul.ozersheli.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant

/**
 * Arms reminders with AlarmManager (docs/platform/assistant.md §4). Exact alarms when allowed (`USE_EXACT_ALARM` /
 * `SCHEDULE_EXACT_ALARM`), otherwise inexact ones that still fire in Doze. A reminder in the past fires right away.
 *
 * A reminder rings once for each time it is set to, however often it is armed: what rang is kept in [rings].
 *
 * One that was asked to come over the whole screen is an alarm clock to Android as well: nothing puts it off, and the
 * phone shows it as its next alarm (`alarm.next` says so too).
 */
class ReminderScheduler(private val context: Context, private val clock: Clock, private val rings: ReminderRings) {
    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    /** A reminder's alarm can start the process, which then arms every reminder: one of the two goes first. */
    private val lock = Mutex()

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    fun schedule(reminder: Reminder) {
        if (reminder.done) {
            cancel(reminder.id)
            return
        }
        val at = maxOf(reminder.triggerAt, clock.millis() + 1_000)
        val operation = pendingIntent(reminder.id)
        try {
            when {
                !canScheduleExact() -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)

                reminder.alertStyle == AlertStyle.FULL ->
                    alarms.setAlarmClock(
                        AlarmManager.AlarmClockInfo(at, openReminders(context, reminder.id)),
                        operation,
                    )

                else -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            }
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
        }
    }

    fun cancel(id: Long) {
        alarms.cancel(pendingIntent(id))
    }

    /** Closes the alert of reminder [id], which rang. */
    fun close(id: Long) = Notifications.cancelReminder(context, id)

    /** The reminder whose alert came last, of those that are still on the phone, and when it came. */
    fun shown(): Pair<Long, Instant>? = Notifications.lastReminder(context)

    /**
     * Arms every open reminder again: each time the process starts, and after boot, an app update or a clock change.
     * One whose time passed and that never rang rings now; one that rang for that time does not ring again.
     */
    suspend fun rescheduleAll(reminders: RemindersRepository) = lock.withLock {
        val open = reminders.pendingNow()
        // One that rang for a time still to come rang on a clock that was ahead, and rings again when it comes.
        rings.retain(open.filter(::isDue))
        for (reminder in open) {
            if (rings.rang(reminder)) moveOn(reminder, reminders) else schedule(reminder)
        }
    }

    /**
     * After the reminders came from a backup, before they are armed: those whose time passed stay open, and do not all
     * ring at once now. They rang where the backup was made; with [until], only those that came due by then did.
     */
    suspend fun passedElsewhere(reminders: RemindersRepository, until: Instant? = null) = lock.withLock {
        val last = until?.toEpochMilli() ?: Long.MAX_VALUE
        rings.recordAll(reminders.pendingNow().filter { isDue(it) && it.triggerAt <= last })
    }

    /**
     * The alarm of reminder [id] went off: [show]s it, unless it rang for this time already, and arms the next time of
     * a repeating one. [show] returns false when it could not be shown, and then it did not ring.
     */
    suspend fun ring(id: Long, reminders: RemindersRepository, show: (Reminder) -> Boolean) = lock.withLock {
        val reminder = reminders.get(id)?.takeIf { !it.done } ?: return@withLock
        if (!isDue(reminder)) {
            // Moved to a later time just as this alarm was set.
            schedule(reminder)
            return@withLock
        }
        // The process that this alarm started may have armed it once more.
        cancel(id)
        if (!rings.rang(reminder) && show(reminder)) rings.record(reminder)
        moveOn(reminder, reminders)
    }

    /** A repeating reminder goes on to its next time as soon as it rang. */
    private suspend fun moveOn(reminder: Reminder, reminders: RemindersRepository) {
        if (reminder.repeat != ReminderRepeat.NONE) reminders.complete(reminder.id)?.let(::schedule)
    }

    private fun isDue(reminder: Reminder): Boolean = reminder.triggerAt <= clock.millis() + SAME_TIME_MS

    private fun pendingIntent(id: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        id.toInt(),
        ReminderReceiver.intent(context, ReminderReceiver.ACTION_FIRE, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        /** An alarm can come a moment early, and the network corrects the clock by seconds: that is the same time. */
        private const val SAME_TIME_MS = 60_000L

        fun reminderUri(id: Long): Uri = "ozer://reminder/$id".toUri()

        /** Opens the reminders, from the alert or the alarm of reminder [id]. */
        fun openReminders(context: Context, id: Long): PendingIntent = PendingIntent.getActivity(
            context,
            id.toInt(),
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_REMINDERS)
                .setData(reminderUri(id))
                .toScreen(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        internal fun Intent.forReminder(id: Long): Intent = setData(reminderUri(id)).putExtra(
            ReminderReceiver.EXTRA_ID,
            id,
        )
    }
}
