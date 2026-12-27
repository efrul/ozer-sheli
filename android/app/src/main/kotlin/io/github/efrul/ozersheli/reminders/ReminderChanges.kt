package io.github.efrul.ozersheli.reminders

import android.content.Context
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository

/**
 * Marks a reminder done, opens it again or deletes it, from a screen or a widget (docs/design/screens.md §5): its alarm
 * goes with it, and the alert that it left on the phone. Nothing is asked before, so each can be taken back.
 */
class ReminderChanges(
    private val context: Context,
    private val reminders: RemindersRepository,
    private val notes: NotesRepository,
    private val scheduler: ReminderScheduler,
) {
    /**
     * A reminder that was changed: how it was, and how it is [now], null when it was deleted. A repeating one that was
     * marked done is open, at its next time.
     */
    class Changed internal constructor(val before: Reminder, val now: Reminder?, internal val notes: List<Long>)

    /** Marks reminder [id] done; null when there is none. */
    suspend fun complete(id: Long): Changed? = change(id) { reminders.complete(id) }

    /** Opens reminder [id], which was done; null when there is none. */
    suspend fun reopen(id: Long): Changed? = change(id) { reminders.reopen(id) }

    /** Deletes reminder [id]; null when there is none. The note that it was set on stays, without it. */
    suspend fun delete(id: Long): Changed? = change(id) {
        reminders.delete(id)
        null
    }

    private suspend fun change(id: Long, to: suspend () -> Reminder?): Changed? {
        val before = reminders.get(id) ?: return null
        val on = notes.remindedBy(id)
        val now = to()
        if (now == null || now.done) scheduler.cancel(id) else scheduler.schedule(now)
        Notifications.cancelReminder(context, id)
        return Changed(before, now, on)
    }

    /** The reminder is again as it was, on its note too. */
    suspend fun takeBack(changed: Changed) {
        val before = changed.before
        reminders.restore(before)
        scheduler.schedule(before)
        val without = notes.get(changed.notes).filter { it.reminderId == null }
        notes.putBack(without.map { it.copy(reminderId = before.id) })
    }
}
