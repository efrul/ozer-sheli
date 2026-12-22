package io.github.efrul.ozersheli.ui.notes

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.withHebrewRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime

/** The note editor's writes: the note, and what hangs on it (docs/design/screens.md §4). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = OzerApp::class)
class NoteEditorViewModelTest {
    private val graph = ApplicationProvider.getApplicationContext<OzerApp>().graph

    /** Runs the main looper, and the editor's half-second save, until [done]; the database works on threads of its own. */
    private fun await(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!done()) {
            assertTrue(what, System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            Thread.sleep(20)
        }
    }

    @Test
    fun `removing a note's reminder, then typing, keeps the note without one`() {
        val note = runBlocking { graph.notes.create("שקשוקה", "עגבניות") }
        val reminder = runBlocking { graph.reminders.create("שקשוקה", Instant.now().plusSeconds(86_400)) }
        runBlocking { graph.notes.setReminder(note.id, reminder.id) }

        val vm = NoteEditorViewModel(graph, note.id)
        await("the note is loaded with its reminder") { vm.draft.value.reminder?.id == reminder.id }

        vm.removeReminder()
        await("the reminder is deleted") { runBlocking { graph.reminders.get(reminder.id) } == null }
        // Typing saves half a second later, over the note as it was loaded.
        vm.update { it.copy(title = "שקשוקה חריפה") }
        await("the title is saved") { runBlocking { graph.notes.get(note.id) }?.title == "שקשוקה חריפה" }
        assertNull(runBlocking { graph.notes.get(note.id) }!!.reminderId)
    }

    @Test
    fun `when the writing ends it is saved at once, and not after a pause`() {
        val vm = NoteEditorViewModel(graph, 0L)
        vm.update { it.copy(title = "קוד הכניסה") }
        vm.saveNow()
        val end = System.nanoTime() + 20_000_000_000
        while (!vm.draft.value.saved) {
            assertTrue("it is saved", System.nanoTime() < end)
            // Only what is due now: the pause of the typing does not pass.
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertEquals("קוד הכניסה", runBlocking { graph.notes.get(vm.draft.value.id) }?.title)
    }

    @Test
    fun `two quick changes on a new note make one note`() {
        val before = runBlocking { graph.notes.search("") }.size
        val vm = NoteEditorViewModel(graph, 0L)
        vm.addLabel("מתכונים")
        vm.setChecklist(true)
        vm.addItem("ביצים")
        await("the row is added") { vm.draft.value.items.isNotEmpty() }
        assertEquals(before + 1, runBlocking { graph.notes.search("") }.size)
        val id = vm.draft.value.id
        assertEquals(listOf("מתכונים"), runBlocking { graph.notes.labels(id) })
        assertEquals(listOf("ביצים"), runBlocking { graph.notes.items(id) }.map { it.text })
    }

    @Test
    fun `a new note with only a reminder is not empty`() {
        val vm = NoteEditorViewModel(graph, 0L)
        val tomorrow = LocalDateTime.now().plusDays(1)
        vm.setReminder(ReminderDraft(text = "להתקשר", date = tomorrow.toLocalDate(), time = tomorrow.toLocalTime()))
        await("the reminder is set") { vm.draft.value.reminder != null }
        assertTrue(!vm.draft.value.isEmpty)
    }

    /** The reminder dialog in a note saves all of it: its priority, and the rule of a yearly Hebrew repeat. */
    @Test
    fun `a note's reminder keeps its priority and its Hebrew rule`() {
        val vm = NoteEditorViewModel(graph, 0L)
        vm.update { it.copy(title = "פורים") }
        val adar = HebrewYearly.dates(14, HebrewYearly.ADAR, null, 5788).single() // a common year: it asks
        vm.setReminder(
            ReminderDraft(
                text = "פורים",
                date = adar,
                time = LocalTime.of(9, 0),
                repeat = ReminderRepeat.HEBREW_YEARLY,
                priority = Reminder.PRIORITY_HIGH,
                hebrewRule = HebrewYearly.BOTH_ADARS,
            ).withHebrewRule(),
        )
        await("the reminder is set") { vm.draft.value.reminder != null }
        val stored = runBlocking { graph.reminders.get(vm.draft.value.reminder!!.id) }!!
        assertEquals(Reminder.PRIORITY_HIGH, stored.priority)
        assertEquals(ReminderRepeat.HEBREW_YEARLY, stored.repeat)
        assertEquals(HebrewYearly.BOTH_ADARS, stored.hebrewRule)
        assertEquals(14 to HebrewYearly.ADAR, stored.hebrewDay to stored.hebrewMonth)
    }
}
