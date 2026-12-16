package io.github.efrul.ozersheli.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.reminders.ReminderScheduler.Companion.forReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZonedDateTime

/** Fires reminders and handles the notification actions. Work runs off the main thread with `goAsync`. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1)
        if (id < 0) return
        val graph = (context.applicationContext as OzerApp).graph
        val pending = goAsync()
        scope.launch {
            try {
                handle(context, intent.action, id, graph)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(context: Context, action: String?, id: Long, graph: io.github.efrul.ozersheli.AppGraph) {
        val reminders = graph.reminders
        val scheduler = graph.reminderScheduler
        when (action) {
            ACTION_FIRE -> {
                val reminder = reminders.get(id) ?: return
                if (reminder.done) return
                Notifications.showReminder(context, reminder)
                // A repeating reminder moves on to its next time as soon as it fires.
                if (reminder.repeat != ReminderRepeat.NONE) reminders.complete(id)?.let(scheduler::schedule)
            }

            ACTION_DONE -> {
                Notifications.cancelReminder(context, id)
                val reminder = reminders.get(id) ?: return
                if (reminder.repeat == ReminderRepeat.NONE) {
                    reminders.complete(id)
                    scheduler.cancel(id)
                }
            }

            ACTION_SNOOZE -> {
                Notifications.cancelReminder(context, id)
                reminders.snooze(id, SNOOZE_MINUTES)?.let(scheduler::schedule)
            }

            ACTION_TOMORROW -> {
                Notifications.cancelReminder(context, id)
                val reminder = reminders.get(id) ?: return
                val zone = graph.clock.zone
                val original = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(reminder.triggerAt), zone)
                val time = if (original.toLocalTime() ==
                    LocalTime.MIDNIGHT
                ) {
                    LocalTime.of(9, 0)
                } else {
                    original.toLocalTime()
                }
                val tomorrow = ZonedDateTime.now(graph.clock).toLocalDate().plusDays(1).atTime(time).atZone(zone)
                val updated = reminder.copy(
                    triggerAt = tomorrow.toInstant().toEpochMilli(),
                    done = false,
                    doneAt = null,
                )
                reminders.update(updated)
                scheduler.schedule(updated)
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "io.github.efrul.ozersheli.reminder.FIRE"
        const val ACTION_DONE = "io.github.efrul.ozersheli.reminder.DONE"
        const val ACTION_SNOOZE = "io.github.efrul.ozersheli.reminder.SNOOZE"
        const val ACTION_TOMORROW = "io.github.efrul.ozersheli.reminder.TOMORROW"
        const val EXTRA_ID = "io.github.efrul.ozersheli.extra.REMINDER_ID"
        const val SNOOZE_MINUTES = 10L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun intent(context: Context, action: String, id: Long): Intent =
            Intent(context, ReminderReceiver::class.java).setAction(action).forReminder(id)
    }
}
