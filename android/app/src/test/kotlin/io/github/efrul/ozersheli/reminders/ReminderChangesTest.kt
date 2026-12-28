package io.github.efrul.ozersheli.reminders

import android.app.AlarmManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.ui.reminders.RemindersViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDateTime

/** Marking a reminder done or deleting it at a tap, and taking it back (docs/design/screens.md §5). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class ReminderChangesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(context, WidgetShots.clock, OzerDatabase::inMemory)
    private val changes = graph.reminderChanges
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms

    @After
    fun close() = graph.appScope.cancel()

    private suspend fun reminder(repeat: ReminderRepeat = ReminderRepeat.NONE): Reminder =
        graph.reminders.create("לקחת תרופה", graph.clock.instant() + Duration.ofHours(2), repeat)
            .also(graph.reminderScheduler::schedule)

    @Test
    fun `one that was deleted comes back with its alarm, on its note`() = runBlocking {
        val reminder = reminder()
        val note = graph.notes.create("תרופות", "").let { graph.notes.setReminder(it.id, reminder.id)!! }

        val deleted = checkNotNull(changes.delete(reminder.id))
        assertNull(graph.reminders.get(reminder.id))
        assertNull(graph.notes.get(note.id)?.reminderId)
        assertTrue(alarms.isEmpty())

        changes.takeBack(deleted)
        assertEquals(reminder, graph.reminders.get(reminder.id))
        assertEquals("the note as it was, in its place", note, graph.notes.get(note.id))
        assertEquals(reminder.triggerAt, alarms.single().triggerAtMs)
    }

    @Test
    fun `one that was marked done is open again`() = runBlocking {
        val reminder = reminder()
        val done = checkNotNull(changes.complete(reminder.id))
        assertEquals(true, done.now?.done)
        assertTrue(alarms.isEmpty())

        changes.takeBack(done)
        assertEquals(reminder, graph.reminders.get(reminder.id))
        assertEquals(1, alarms.size)
    }

    @Test
    fun `a repeating one that was marked done goes back from its next time`() = runBlocking {
        val reminder = reminder(ReminderRepeat.DAILY)
        val done = checkNotNull(changes.complete(reminder.id))
        assertEquals(false, done.now?.done)
        assertNotEquals(reminder.triggerAt, done.now?.triggerAt)

        changes.takeBack(done)
        assertEquals(reminder, graph.reminders.get(reminder.id))
        assertEquals(reminder.triggerAt, alarms.single().triggerAtMs)
    }

    @Test
    fun `a second tap on the same time does not skip the next one`() = runBlocking {
        val daily = reminder(ReminderRepeat.DAILY)
        val next = checkNotNull(changes.complete(daily.id, daily.triggerAt)?.now)
        assertNull(changes.complete(daily.id, daily.triggerAt))
        assertEquals(next, graph.reminders.get(daily.id))

        val once = reminder()
        assertNotNull(changes.complete(once.id, once.triggerAt))
        assertNull("it is done, and stays what the first tap made it", changes.complete(once.id, once.triggerAt))
    }

    @Test
    fun `a second tap on a row of the reminders screen does not skip the next time`() = runBlocking {
        val daily = reminder(ReminderRepeat.DAILY)
        val row = RemindersViewModel.row(daily, LocalDateTime.now(graph.clock), graph.clock.zone, tomorrow = "מחר")
        val next = checkNotNull(changes.complete(row.id, row.triggerAt)?.now)
        assertNull(changes.complete(row.id, row.triggerAt))
        assertEquals(next, graph.reminders.get(daily.id))
    }

    @Test
    fun `there is nothing to change when it is gone`() = runBlocking {
        assertNull(changes.delete(99))
        assertNull(changes.complete(99))
        assertNotNull(reminder())
        Unit
    }
}
