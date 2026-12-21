package io.github.efrul.ozersheli.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ReminderRingsTest {
    private val store = MemoryStore()
    private val rings = ReminderRings(store)

    private fun reminder(id: Long, at: Long) = Reminder(id = id, text = "לשתות מים", triggerAt = at, createdAt = 0)

    @Test
    fun aRingCountsOnlyForTheTimeItRangFor() = runTest {
        val reminder = reminder(id = 7, at = 1_000)
        assertFalse(rings.rang(reminder))

        rings.record(reminder)
        assertTrue(rings.rang(reminder))
        assertFalse("another reminder for the same time", rings.rang(reminder.copy(id = 8)))
        val snoozed = reminder.copy(triggerAt = 2_000)
        assertFalse("snoozed, it rings again", rings.rang(snoozed))

        rings.record(snoozed)
        assertTrue(rings.rang(snoozed))
    }

    @Test
    fun onlyTheRingsOfOpenRemindersAreKept() = runTest {
        val open = reminder(id = 1, at = 1_000)
        val moved = reminder(id = 2, at = 1_000)
        val gone = reminder(id = 3, at = 1_000)
        listOf(open, moved, gone).forEach { rings.record(it) }

        rings.retain(listOf(open, moved.copy(triggerAt = 2_000)))
        assertTrue(rings.rang(open))
        assertFalse(rings.rang(moved))
        assertFalse(rings.rang(gone))
        assertEquals("the file does not grow", 1, store.data.value.asMap().size)
    }

    /** A reminder that rings twice is better than one that does not ring. */
    @Test
    fun aFileThatFailsSaysThatNothingRang() = runTest {
        val broken = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("unreadable") }

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("no space left")
        }
        val rings = ReminderRings(broken)
        val reminder = reminder(id = 1, at = 1_000)
        rings.record(reminder)
        rings.retain(listOf(reminder))
        assertFalse(rings.rang(reminder))
    }

    private class MemoryStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
