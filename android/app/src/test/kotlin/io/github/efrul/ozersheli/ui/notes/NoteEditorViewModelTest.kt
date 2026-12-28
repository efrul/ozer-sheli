package io.github.efrul.ozersheli.ui.notes

import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.executors.NoteTrash
import io.github.efrul.ozersheli.ui.common.Dictated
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
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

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
        vm.setLabel("מתכונים", on = true)
        vm.update { it.asChecklist(true).addRow("ביצים") }
        vm.saveNow()
        await("the row is added") {
            val id = vm.draft.value.id
            id != 0L && runBlocking { graph.notes.items(id) }.map { it.text } == listOf("ביצים")
        }
        await("and the label") { runBlocking { graph.notes.labels(vm.draft.value.id) } == listOf("מתכונים") }
        assertEquals(before + 1, runBlocking { graph.notes.search("") }.size)
    }

    private fun stored(id: Long) = runBlocking { graph.notes.get(id) }

    private fun rows(id: Long) = runBlocking { graph.notes.items(id) }.sortedBy { it.position }.map { it.text }

    private fun checklist(vararg texts: String): Long = runBlocking {
        graph.notes.create("לטיול", "", rows = texts.map { NoteItem(noteId = 0, text = it) }).id
    }

    private fun opened(id: Long) = NoteEditorViewModel(graph, id).also { vm ->
        await("the note is loaded") { vm.draft.value.loaded }
    }

    @Test
    fun `rows are saved in the order they are left in, once each`() {
        val id = checklist("מגבת", "כובע", "מים")
        val vm = opened(id)
        val (towel, hat, water) = vm.draft.value.items.map { it.id }
        vm.update { it.reorder(listOf(water, towel, hat)) }
        vm.update { d -> d.setRow(d.items.first { it.id == towel }.copy(text = "מגבת\nקרם")) }
        vm.saveNow()
        await("they are saved") { rows(id) == listOf("מים", "מגבת", "קרם", "כובע") }
        // The new row has no id of its own here, and a second save does not add it again.
        vm.update { d -> d.setRow(d.items.first { it.text == "קרם" }.copy(text = "קרם הגנה")) }
        vm.saveNow()
        await("changed in place") { rows(id) == listOf("מים", "מגבת", "קרם הגנה", "כובע") }
    }

    @Test
    fun `a change is taken back and done again, and both are saved`() {
        val id = checklist("מגבת", "כובע")
        val vm = opened(id)
        assertNull("nothing to take back in a note that was only opened", vm.draft.value.before)
        vm.update { d -> d.removeRow(d.items.first().id) }
        vm.saveNow()
        await("the row is gone") { rows(id) == listOf("כובע") }
        vm.undo(writing = false)
        assertEquals(listOf("מגבת", "כובע"), vm.draft.value.items.map { it.text })
        assertNull("it does not start to write", vm.draft.value.writeIn)
        await("and back") { rows(id) == listOf("מגבת", "כובע") }
        vm.redo(writing = true)
        await("and gone again") { rows(id) == listOf("כובע") }
        assertNull(vm.draft.value.after)
        // The color and the pin are not part of it.
        vm.update { it.copy(color = "red", pinned = true) }
        assertNull(vm.draft.value.after)
        vm.undo(writing = false)
        await("only what is written") { rows(id).size == 2 }
        assertEquals("red" to true, stored(id)!!.color to stored(id)!!.pinned)
    }

    /** What was taken back is what was last read of the note, and it looked as if there was nothing to save. */
    @Test
    fun `a change that is taken back while it is being saved is taken back in the note too`() {
        val id = checklist("מגבת", "כובע")
        val vm = opened(id)
        val held = CountDownLatch(1)
        val done = CountDownLatch(1)
        // Something else writes for long, such as a backup that is put back.
        val writing = thread {
            runBlocking {
                graph.database.withTransaction {
                    held.countDown()
                    done.await()
                }
            }
        }
        held.await()
        vm.update { d -> d.removeRow(d.items.first().id) }
        vm.saveNow()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        vm.undo(writing = false)
        repeat(20) {
            looper.idleFor(Duration.ofMillis(100))
            Thread.sleep(5)
        }
        done.countDown()
        writing.join()
        await("it is saved") { vm.draft.value.saved }
        Thread.sleep(200)
        await("as it is shown") { rows(id) == listOf("מגבת", "כובע") }
    }

    /** The message with "ביטול" is the app's, and is still there after the editor was left. */
    @Test
    fun `rows that were cleared come back after the editor was left too`() {
        val packing = listOf(NoteItem(noteId = 0, text = "דרכון", done = true), NoteItem(noteId = 0, text = "מטען"))
        val id = runBlocking { graph.notes.create("אריזה", "", rows = packing) }.id
        val store = ViewModelStore()
        val factory = viewModelFactory { initializer { NoteEditorViewModel(graph, id) } }
        val vm = ViewModelProvider(store, factory)[NoteEditorViewModel::class.java]
        await("the note is loaded") { vm.draft.value.loaded }
        val all = vm.draft.value.items
        vm.update { it.removeRows(setOf(all.first().id)) }
        store.clear()
        await("the row is cleared") { rows(id) == listOf("מטען") }

        Thread.sleep(50) // What was saved on leaving is read again first, and this one has to be later.
        runBlocking { graph.notes.append(id, "אוזניות") }
        vm.takeBack { it.putBack(all.take(1), all) }
        await("it is back, with what was written since") { rows(id) == listOf("דרכון", "מטען", "אוזניות") }
    }

    @Test
    fun `what a request adds to the open note comes in, and can be taken back`() {
        val id = checklist("מגבת")
        val vm = opened(id)
        Thread.sleep(5) // The note's time is in milliseconds, and this one has to be later.
        runBlocking { graph.notes.append(id, "כובע") }
        await("it is here") { vm.draft.value.items.map { it.text } == listOf("מגבת", "כובע") }
        assertTrue(vm.draft.value.saved)
        vm.undo(writing = false)
        await("and out") { rows(id) == listOf("מגבת") }
    }

    @Test
    fun `a note that is put away is left as it is, and one that is taken out stays open`() {
        val id = checklist("מגבת")
        val vm = opened(id)
        vm.update { it.copy(title = "לחופשה", pinned = true) }
        var before: Note? = null
        vm.archive(true) { before = it }
        await("it is in the archive") { stored(id)?.archivedAt != null }
        await("and what is said about it has what to go back to") { before != null }
        assertEquals("with what was just written", "לחופשה" to true, before!!.title to before!!.pinned)
        assertEquals(false, vm.draft.value.archived)

        val again = opened(id)
        assertTrue(again.draft.value.archived)
        again.archive(false)
        await("it is out") { stored(id)?.archivedAt == null }
        await("and the editor says so") { !again.draft.value.archived }
    }

    @Test
    fun `a note goes to the trash with its reminder, where it can only be read`() {
        val id = checklist("מגבת")
        val reminder = runBlocking { graph.reminders.create("לטיול", Instant.now().plusSeconds(86_400)) }
        runBlocking { graph.notes.setReminder(id, reminder.id) }
        val vm = opened(id)
        var thrown: NoteTrash.Thrown? = null
        vm.delete { thrown = it }
        await("it is thrown out") { thrown != null }
        assertTrue(stored(id)?.deletedAt != null)
        assertNull(runBlocking { graph.reminders.get(reminder.id) })

        val inTrash = opened(id)
        assertTrue(inTrash.draft.value.trashed)
        inTrash.update { it.copy(title = "אחר") }
        inTrash.saveNow()
        assertEquals("nothing is written in it", "לטיול", inTrash.draft.value.title)
        inTrash.takeOut()
        await("it is out, and can be written in") { !inTrash.draft.value.trashed }
        inTrash.update { it.copy(title = "לים") }
        inTrash.saveNow()
        await("it is saved") { stored(id)?.title == "לים" }

        runBlocking { graph.noteTrash.takeBack(thrown!!) }
        assertEquals("undo brings the reminder too", reminder.id, stored(id)?.reminderId)
        inTrash.deleteForever {}
        await("for good") { stored(id) == null }
    }

    @Test
    fun `a new note that nothing is written in is not thrown out, and is not there`() {
        val before = runBlocking { graph.notes.search("") }.size
        val vm = NoteEditorViewModel(graph, 0L)
        var called = false
        vm.delete { thrown ->
            called = true
            assertNull(thrown)
        }
        await("it is left") { called }
        assertEquals(before, runBlocking { graph.notes.search("") }.size)
    }

    @Test
    fun `a copy has what was just written`() {
        val id = checklist("מגבת")
        val vm = opened(id)
        vm.update { it.addRow("כובע") }
        var copy = 0L
        vm.copy { copy = it }
        await("it is made") { copy != 0L }
        assertTrue(copy != id)
        assertEquals(listOf("מגבת", "כובע"), rows(copy))
        assertEquals(listOf("מגבת", "כובע"), rows(id))
    }

    @Test
    fun `a label that gets another name has it here too`() {
        val id = checklist("מגבת")
        runBlocking { graph.notes.setLabels(id, listOf("טיול")) }
        val vm = opened(id)
        vm.changeLabel("טיול", " חופשה ")
        assertEquals(listOf("חופשה"), vm.draft.value.labels)
        await("and in the note") { runBlocking { graph.notes.labels(id) } == listOf("חופשה") }
        vm.changeLabel("חופשה", null)
        await("without it") { runBlocking { graph.notes.labels(id) }.isEmpty() }
        assertTrue(vm.draft.value.labels.isEmpty())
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

    /** Each check is written at once: the card, the widget and a request see it without waiting for the page. */
    @Test
    fun `a check and a quantity are saved at once, and the check is taken back by another tap`() {
        val id = checklist("חלב", "לחם")
        val vm = opened(id)
        val milk = vm.draft.value.items.first().id
        vm.update { it.check(setOf(milk)) }
        vm.update { it.step(vm.draft.value.items.last().id, up = true) }
        val end = System.nanoTime() + 20_000_000_000
        while (saved(id) != listOf(Triple("חלב", true, null), Triple("לחם", false, "×2"))) {
            assertTrue("${saved(id)}", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        vm.update { it.check(setOf(milk), done = false) }
        await("it is open again, in its place") { saved(id).first() == Triple("חלב", false, null) }
    }

    private fun saved(id: Long) = runBlocking { graph.notes.items(id) }.sortedBy { it.position }
        .map { Triple(it.text, it.done, it.quantity) }

    @Test
    fun `rows are moved to another list with their checks and quantities, and come back`() {
        val other = runBlocking { graph.lists.named("לטיול הבא") }.id
        val id = runBlocking {
            graph.notes.create(
                title = "לטיול",
                body = "",
                rows = listOf(
                    NoteItem(noteId = 0, text = "מגבת", quantity = "×2"),
                    NoteItem(noteId = 0, text = "כובע", done = true),
                    NoteItem(noteId = 0, text = "מים"),
                ),
            )
        }.id
        val vm = opened(id)
        var back: (suspend () -> Unit)? = null
        vm.move(vm.draft.value.items.take(2).mapTo(HashSet()) { it.id }, { other }) { back = it }
        await("they are there") { saved(other) == listOf(Triple("מגבת", false, "×2"), Triple("כובע", true, null)) }
        await("and not here") { rows(id) == listOf("מים") }
        await("and it is said") { back != null }
        assertEquals(listOf("מים"), vm.draft.value.items.map { it.text })
        runBlocking { back!!() }
        await("they are back in their places") { rows(id) == listOf("מגבת", "כובע", "מים") }
        assertEquals(emptyList<String>(), rows(other))
        await("and the page shows them") { vm.draft.value.items.map { it.text } == listOf("מגבת", "כובע", "מים") }
    }

    /** A list that is open here can be checked in the widget, in its card and by a request. */
    @Test
    fun `what is checked elsewhere is seen here, and what is changed here does not take it back`() {
        val id = checklist("חלב", "לחם")
        val vm = opened(id)
        val (milk, bread) = vm.draft.value.items.map { it.id }
        runBlocking { graph.lists.setDone(milk, true) }
        await("it is seen") { vm.draft.value.done.map { it.text } == listOf("חלב") }
        runBlocking { graph.lists.setDone(milk, false) }
        // Not read here yet, or read: a change to another row leaves it as it is.
        vm.update { d -> d.setRow(d.items.first { it.id == bread }.copy(text = "לחם מחמצת")) }
        vm.saveNow()
        await("both are saved") {
            saved(id) == listOf(Triple("חלב", false, null), Triple("לחם מחמצת", false, null))
        }
    }

    @Test
    fun `what is dictated quickly is done in its order`() {
        val id = checklist("אוהל")
        val vm = opened(id)
        repeat(30) {
            vm.dictated(Dictated.Words("פנס"))
            vm.dictated(Dictated.DropLine)
        }
        vm.dictated(Dictated.Words("כרית"))
        vm.saveNow()
        await("only what is left") { rows(id) == listOf("אוהל", "כרית") }
    }
}
