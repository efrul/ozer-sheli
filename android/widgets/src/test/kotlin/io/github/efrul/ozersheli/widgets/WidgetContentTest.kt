package io.github.efrul.ozersheli.widgets

import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.widgets.config.NotesSource
import io.github.efrul.ozersheli.widgets.nextup.NextUpItem
import io.github.efrul.ozersheli.widgets.nextup.nextUpItems
import io.github.efrul.ozersheli.widgets.note.chosen
import io.github.efrul.ozersheli.widgets.note.from
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What the note, notes and next up widgets choose to show, and how they write days. */
class WidgetContentTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = LocalDate.of(2026, 12, 16) // a Wednesday

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Instant =
        day.atTime(hour, minute).atZone(zone).toInstant()

    private fun reminder(id: Long, text: String, at: Instant) =
        Reminder(id = id, text = text, triggerAt = at.toEpochMilli(), createdAt = 0)

    private fun note(id: Long, pinned: Boolean = false, updatedAt: Long = id) =
        Note(id = id, title = "note $id", body = "", pinned = pinned, createdAt = 0, updatedAt = updatedAt)

    @Test
    fun nextUpMergesTheAlarmWithRemindersByTime() {
        val laundry = reminder(1, "laundry", at(today, 9))
        val call = reminder(2, "call", at(today, 17, 30))
        val bills = reminder(3, "bills", at(today.plusDays(1), 8))
        val alarm = at(today.plusDays(1), 6, 30)

        val items = nextUpItems(listOf(laundry, call, bills), alarm)

        assertEquals(
            listOf(
                NextUpItem.Task(1, "laundry", at(today, 9)),
                NextUpItem.Task(2, "call", at(today, 17, 30)),
                NextUpItem.Alarm(alarm),
                NextUpItem.Task(3, "bills", at(today.plusDays(1), 8)),
            ),
            items,
        )
    }

    @Test
    fun nextUpKeepsOverdueRemindersFirstAndStopsAtTheLimit() {
        val overdue = reminder(9, "overdue", at(today.minusDays(1), 20))
        val later = (1L..20L).map { reminder(it, "r$it", at(today, 10).plusSeconds(it * 60)) }

        val items = nextUpItems(later + overdue, alarm = null, limit = 3)

        assertEquals(listOf(9L, 1L, 2L), items.map { it.key })
    }

    @Test
    fun theAlarmHasAKeyNoReminderUses() {
        assertEquals(-1L, NextUpItem.Alarm(at(today, 6)).key)
    }

    @Test
    fun daysNextToATimeReadNaturally() {
        fun day(date: LocalDate) = WidgetDates.day(date, today, tomorrow = "מחר", yesterday = "אתמול")
        assertNull(day(today))
        assertEquals("מחר", day(today.plusDays(1)))
        assertEquals("אתמול", day(today.minusDays(1)))
        assertEquals("יום שישי", day(today.plusDays(2)))
        assertEquals("24.12", day(today.plusDays(8)))
        assertEquals("רביעי", WidgetDates.shortWeekday(today))
        assertEquals("16 בדצמבר", WidgetDates.dayMonth(today))
        assertEquals("06:30", WidgetDates.time(LocalTime.of(6, 30)))
    }

    @Test
    fun theNoteWidgetShowsTheChosenNoteFirst() {
        val notes = listOf(note(1, pinned = true), note(2), note(3))
        assertEquals(listOf(3L, 1L, 2L), notes.chosen(3).map { it.id })
        // No choice, or a deleted note: the app's first note (the latest pinned one).
        assertEquals(listOf(1L, 2L, 3L), notes.chosen(null).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), notes.chosen(42).map { it.id })
        assertEquals(emptyList<Note>(), emptyList<Note>().chosen(null))
    }

    @Test
    fun theNotesWidgetPutsPinnedNotesFirstOrGoesByTheLastEdit() {
        val notes = listOf(
            note(1, pinned = true, updatedAt = 10),
            note(4, pinned = true, updatedAt = 5),
            note(2, updatedAt = 30),
            note(3, updatedAt = 20),
        )
        assertEquals(listOf(1L, 4L, 2L, 3L), notes.from(NotesSource.PINNED).map { it.id })
        assertEquals(listOf(2L, 3L, 1L, 4L), notes.from(NotesSource.RECENT).map { it.id })
    }
}
