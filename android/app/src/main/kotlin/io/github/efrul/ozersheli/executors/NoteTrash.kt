package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository

/**
 * Throws notes in the trash and takes them back (docs/design/screens.md §4), from a screen or by a request. A note's
 * reminder goes with it, so that what was thrown out does not ring.
 */
class NoteTrash(
    private val notes: NotesRepository,
    private val reminders: RemindersRepository,
    private val alarms: ReminderAlarms,
) {
    /** What was thrown out, as it was before. */
    class Thrown internal constructor(internal val notes: List<Note>, internal val reminders: List<Reminder>)

    /** Throws the notes [ids] out. [takeBack] undoes it, their reminders too. */
    suspend fun throwOut(ids: Collection<Long>): Thrown {
        val thrown = notes.get(ids)
        val rings = thrown.mapNotNull { note -> note.reminderId?.let { reminders.get(it) } }
        notes.throwOut(ids)
        for (reminder in rings) {
            alarms.cancel(reminder.id)
            reminders.delete(reminder.id)
        }
        return Thrown(thrown, rings)
    }

    suspend fun takeBack(thrown: Thrown) {
        for (reminder in thrown.reminders) {
            reminders.restore(reminder)
            if (!reminder.done) alarms.schedule(reminder)
        }
        notes.putBack(thrown.notes)
    }
}
