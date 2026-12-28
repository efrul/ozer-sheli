package io.github.efrul.ozersheli.ui.notes

import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.ui.common.Dictated
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What writing does to a note (docs/design/screens.md §4): the rows of a checklist, and one step of "ביטול". */
class NoteDraftTest {
    private fun checklist(vararg texts: String) = NoteDraft(
        id = 7,
        loaded = true,
        checklist = true,
        items = texts.mapIndexed { i, text -> NoteItem(id = i + 1L, noteId = 7, text = text, position = i) },
    )

    private val NoteDraft.texts get() = items.map { it.text }

    private fun NoteDraft.type(id: Long, text: String) = setRow(items.first { it.id == id }.copy(text = text))

    @Test
    fun `enter at the end of a row starts the next one`() {
        val draft = checklist("חלב", "לחם").type(1, "חלב\n")
        assertEquals(listOf("חלב", "", "לחם"), draft.texts)
        val added = draft.items[1]
        assertTrue("it is not saved yet", added.id < 0)
        assertEquals("the writing goes on in it", Cursor(NoteField.Row(added.id), 0), draft.writeIn)
    }

    @Test
    fun `enter inside a row takes what is after the cursor to a row of its own`() {
        val draft = checklist("חלב ביצים", "לחם").type(1, "חלב\n ביצים")
        assertEquals(listOf("חלב", " ביצים", "לחם"), draft.texts)
        assertEquals("before what was after it", 0, draft.writeIn?.at)
    }

    @Test
    fun `several lines that are pasted are several rows, and the writing is after them`() {
        val draft = checklist("קניות: היום").type(1, "קניות: חלב\nביצים\nלחם היום")
        assertEquals(listOf("קניות: חלב", "ביצים", "לחם היום"), draft.texts)
        val last = draft.items.last()
        assertEquals(Cursor(NoteField.Row(last.id), "לחם ".length), draft.writeIn)
        assertEquals("each is a row of its own", 3, draft.items.map { it.id }.toSet().size)
    }

    @Test
    fun `enter in an empty row does nothing`() {
        val draft = checklist("חלב", "")
        assertSame(draft, draft.type(2, "\n"))
    }

    @Test
    fun `delete at the start of a row joins it to the one before`() {
        val draft = checklist("חלב", "ביצים", "לחם").joinRow(2)
        assertEquals(listOf("חלבביצים", "לחם"), draft.texts)
        assertEquals("where they were joined", Cursor(NoteField.Row(1), 3), draft.writeIn)
        val first = checklist("חלב", "לחם")
        assertSame("there is none before the first", first, first.joinRow(1))
        // A checked row is under the others, and not the one before.
        val checked = checklist("חלב", "ביצים", "לחם").check(setOf(2))
        assertEquals(listOf("חלבלחם", "ביצים"), checked.joinRow(3).texts)
    }

    @Test
    fun `open rows are dragged among themselves, and a checked one keeps its place`() {
        val draft = checklist("א", "ב", "ג", "ד").check(setOf(2))
        assertEquals(listOf(1L, 3L, 4L), draft.open.map { it.id })
        val dragged = draft.reorder(listOf(4, 1, 3))
        assertEquals(listOf(4L, 1L, 3L), dragged.open.map { it.id })
        assertEquals("in its place", listOf(4L, 2L, 1L, 3L), dragged.check(setOf(2), done = false).open.map { it.id })
    }

    @Test
    fun `checks are taken off together, and put back`() {
        val draft = checklist("א", "ב", "ג").check(setOf(1, 3))
        val off = draft.check(setOf(1, 3), done = false)
        assertTrue(off.done.isEmpty())
        assertEquals(draft, off.checksOf(draft.done))
        // Only on those: another that was checked since stays so.
        assertEquals(3, off.check(setOf(2)).checksOf(draft.done).done.size)
    }

    @Test
    fun `checked rows that were cleared come back to their places`() {
        val draft = checklist("א", "ב", "ג").check(setOf(1, 3))
        val cleared = draft.removeRows(setOf(1, 3)).addRow("ד")
        assertEquals(listOf("ב", "ד"), cleared.texts)
        assertEquals(listOf("א", "ב", "ג", "ד"), cleared.putBack(draft.done, draft.items).texts)
        // Of two that were swiped away, one after the other, each "ביטול" returns its own.
        val one = draft.removeRow(1)
        val two = one.removeRow(2)
        assertEquals(listOf("א", "ג"), two.putBack(draft.items.take(1), draft.items).texts)
    }

    @Test
    fun `a new row never gets the id of one that was taken out and may come back`() {
        val added = checklist("א").addRow("ב")
        val swiped = added.removeRow(added.items.last().id).addRow("ג")
        assertEquals(listOf("א", "ב", "ג"), swiped.putBack(added.items.drop(1), added.items).texts)
    }

    @Test
    fun `what is typed is a row for each comma or line, with its quantity at its side`() {
        val draft = checklist("א").addTyped("חלב וביצים, 2 לחם\nחצי קילו גבינה,, ")
        assertEquals(listOf("א", "חלב וביצים", "לחם", "גבינה"), draft.texts)
        assertEquals(listOf(null, null, "×2", "0.5 ק״ג"), draft.items.map { it.quantity })
    }

    @Test
    fun `what is dictated is split as a request is, and only what was added here is corrected`() {
        val draft = checklist("אוהל").dictated(Dictated.Words("שק שינה\nפנס, מים", first = true))
        assertEquals(listOf("אוהל", "שק שינה", "פנס", "מים"), draft.texts)
        val fewer = draft.dictated(Dictated.DropLine).dictated(Dictated.DropWord)
        assertEquals(listOf("אוהל", "שק שינה"), fewer.texts)
        // What was there before is not taken by "the last one".
        val none = fewer.dictated(Dictated.DropWord).dictated(Dictated.DropLine).dictated(Dictated.DropLine)
        assertEquals(listOf("אוהל", "כרית"), none.dictated(Dictated.Words("כרית")).texts)
    }

    @Test
    fun `one more, and one less`() {
        val draft = checklist("קפה").step(1, up = true)
        assertEquals("×2", draft.items.single().quantity)
        assertNull(draft.step(1, up = false).items.single().quantity)
    }

    @Test
    fun `the lines of the text become rows, and rows go back to the text`() {
        val draft = NoteDraft(loaded = true, title = "לטיול", body = "- מגבת\n\n• כובע\n קרם הגנה ")
        val list = draft.asChecklist(true)
        assertEquals(listOf("מגבת", "כובע", "קרם הגנה"), list.texts)
        assertEquals("", list.body)
        assertEquals("מגבת\nכובע\nקרם הגנה", list.asChecklist(false).body)
        val some = list.check(setOf(list.items.first().id)).step(list.items.last().id, up = true)
        assertEquals(
            "the open ones first, with their quantities",
            "כובע\n2 קרם הגנה\nמגבת",
            some.asChecklist(false).body,
        )
        assertSame(list, list.asChecklist(true))
    }

    @Test
    fun `a note is sent as text, with what is checked marked`() {
        val draft = checklist("מגבת", "כובע", "").check(setOf(1)).withoutBlankRows()
        assertEquals("לטיול\n• כובע\n✓ מגבת", draft.copy(title = "לטיול").asText())
        assertEquals("שורה\nועוד", NoteDraft(body = "שורה\nועוד").asText())
    }

    @Test
    fun `the writing goes to where a change was`() {
        val old = checklist("חלב", "ביצים", "לחם").written
        fun at(draft: NoteDraft) = draft.written.changeFrom(old)
        assertEquals(Cursor(NoteField.Row(2), 4), at(checklist("חלב", "ביצה", "לחם")))
        assertEquals("a row that is gone: the end of the one before", Cursor(NoteField.Row(1), 3), at(checklist("חלב")))
        assertNull("only a check", at(checklist("חלב", "ביצים", "לחם").check(setOf(1))))
        assertEquals(
            Cursor(NoteField.Body, "שורה א ".length),
            Written(body = "שורה א ועוד").changeFrom(Written(body = "שורה ועוד")),
        )
    }

    // What "ביטול" takes back.

    private fun type(history: WritingHistory<String>, from: String, vararg steps: String): String {
        var text = from
        for (step in steps) {
            history.changed(text, Typed.of(NoteField.Body, text, step))
            text = step
        }
        return text
    }

    @Test
    fun `typing is taken back a word at a time`() {
        val history = WritingHistory<String>()
        var text = type(history, "", "ל", "לק", "לקנ", "לקנו", "לקנות", "לקנות ", "לקנות ח", "לקנות חל", "לקנות חלב")
        text = history.undo(text)!!
        assertEquals("לקנות ", text)
        text = history.undo(text)!!
        assertEquals("", text)
        assertNull(history.undo(text))
        text = history.redo(text)!!
        text = history.redo(text)!!
        assertEquals("לקנות חלב", text)
        assertNull(history.redo(text))
    }

    @Test
    fun `deleting is a step of its own, and something new clears what was taken back`() {
        val history = WritingHistory<String>()
        var text = type(history, "", "ח", "חל", "חלב", "חל", "ח")
        text = history.undo(text)!!
        assertEquals("חלב", text)
        assertEquals("ח", history.next)
        text = type(history, text, "חלבה")
        assertNull(history.next)
        assertEquals("חלב", history.undo(text))
    }

    @Test
    fun `writing in another field, or another change, is a step of its own`() {
        val history = WritingHistory<String>()
        history.changed("0", Typed.of(NoteField.Title, "", "א"))
        history.changed("1", Typed.of(NoteField.Title, "א", "אב"))
        history.changed("2", Typed.of(NoteField.Body, "", "ג"))
        history.changed("3")
        assertEquals("3", history.undo("4"))
        assertEquals("2", history.undo("3"))
        assertEquals("0", history.undo("2"))
    }
}
