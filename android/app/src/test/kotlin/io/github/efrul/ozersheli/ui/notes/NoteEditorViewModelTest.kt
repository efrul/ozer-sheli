package io.github.efrul.ozersheli.ui.notes

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.model.ReminderRepeat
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
        vm.setReminder("להתקשר", LocalDateTime.now().plusDays(1), ReminderRepeat.NONE)
        await("the reminder is set") { vm.draft.value.reminder != null }
        assertTrue(!vm.draft.value.isEmpty)
    }
}
