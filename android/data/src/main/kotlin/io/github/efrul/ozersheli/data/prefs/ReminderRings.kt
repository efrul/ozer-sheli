package io.github.efrul.ozersheli.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.efrul.ozersheli.data.model.Reminder
import kotlinx.coroutines.flow.first
import java.io.IOException

/** The file of [ReminderRings]: one of its own, since it is written each time a reminder rings. */
val Context.reminderRingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "reminder_rings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Which reminders rang, and for which of their times. Every open reminder is armed again each time the process starts,
 * and one whose time passed rings then, late; this tells the one that was missed from the one that rang and was left
 * open. In DataStore and not in Room, so that it needs no version of the database
 * (docs/design/review-2026-12-use.md, U1).
 *
 * A file that cannot be read or written never keeps a reminder from ringing: at worst it rings twice.
 */
class ReminderRings(private val store: DataStore<Preferences>) {
    /** Remembers that [reminder] rang for the time it is set to. */
    suspend fun record(reminder: Reminder) = edit { it[key(reminder.id)] = reminder.triggerAt }

    /** Remembers that each of [reminders] rang for the time it is set to, elsewhere: they came from a backup. */
    suspend fun recordAll(reminders: List<Reminder>) = edit { rings ->
        for (reminder in reminders) rings[key(reminder.id)] = reminder.triggerAt
    }

    /** Whether [reminder] rang for the time it is set to. One that was snoozed or moved since did not. */
    suspend fun rang(reminder: Reminder): Boolean = try {
        store.data.first()[key(reminder.id)] == reminder.triggerAt
    } catch (_: IOException) {
        false
    }

    /** Forgets every ring but those of [reminders] for the times they are set to. */
    suspend fun retain(reminders: List<Reminder>) {
        val times = reminders.associate { key(it.id).name to it.triggerAt }
        edit { rings ->
            rings.asMap().filter { (key, time) -> times[key.name] != time }.keys.forEach { rings.remove(it) }
        }
    }

    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        try {
            store.edit { change(it) }
        } catch (_: IOException) {
            // No room left, or the storage failed: the reminder rang all the same.
        }
    }

    private companion object {
        fun key(id: Long) = longPreferencesKey("rang.$id")
    }
}
