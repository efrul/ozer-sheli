package io.github.efrul.ozersheli.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ReminderRingsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun TestScope.store(): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.newFile("rings.preferences_pb") }

    private fun reminder(id: Long, at: Long) = Reminder(id = id, text = "לשתות מים", triggerAt = at, createdAt = 0)

    @Test
    fun aRingCountsOnlyForTheTimeItRangFor() = runTest(UnconfinedTestDispatcher()) {
        val rings = ReminderRings(store())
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
    fun onlyTheRingsOfOpenRemindersAreKept() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        val rings = ReminderRings(store)
        val open = reminder(id = 1, at = 1_000)
        val moved = reminder(id = 2, at = 1_000)
        val gone = reminder(id = 3, at = 1_000)
        listOf(open, moved, gone).forEach { rings.record(it) }

        rings.retain(listOf(open, moved.copy(triggerAt = 2_000)))
        assertTrue(rings.rang(open))
        assertFalse(rings.rang(moved))
        assertFalse(rings.rang(gone))
        assertEquals("the file does not grow", 1, store.data.first().asMap().size)
    }

    /** A reminder that rings twice is better than one that does not ring. */
    @Test
    fun aFileThatFailsSaysThatNothingRang() = runTest(UnconfinedTestDispatcher()) {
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
}
