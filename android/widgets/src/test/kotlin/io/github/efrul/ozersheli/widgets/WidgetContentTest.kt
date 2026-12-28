package io.github.efrul.ozersheli.widgets

import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.config.NotesSource
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import io.github.efrul.ozersheli.widgets.hebrewdate.SideTime
import io.github.efrul.ozersheli.widgets.hebrewdate.Zman
import io.github.efrul.ozersheli.widgets.nextup.NextUpItem
import io.github.efrul.ozersheli.widgets.nextup.nextUpChange
import io.github.efrul.ozersheli.widgets.nextup.nextUpItems
import io.github.efrul.ozersheli.widgets.note.asRead
import io.github.efrul.ozersheli.widgets.note.chosen
import io.github.efrul.ozersheli.widgets.note.from
import io.github.efrul.ozersheli.widgets.suggest.SuggestionsWidget
import io.github.efrul.ozersheli.widgets.suggest.description
import io.github.efrul.ozersheli.widgets.suggest.forWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * What the note, notes, next up, Hebrew date and suggested actions widgets choose to show, and how they write days.
 */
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

    /** It is drawn again when that happens: at 04:16 it still had the date of the day before. */
    @Test
    fun nextUpIsRightUntilAReminderComesAnEventIsOverOrTheDayIs() {
        val evening = today.atTime(20, 0).atZone(zone)
        val overdue = NextUpItem.Task(1, "overdue", at(today, 9))
        val meeting = NextUpItem.Event(40, "team", at(today, 19), at(today, 21), key = -2)
        val call = NextUpItem.Task(2, "call", at(today, 20, 30))
        val tomorrow = NextUpItem.Alarm(at(today.plusDays(1), 6))

        assertEquals(at(today, 20, 30), nextUpChange(listOf(overdue, meeting, call, tomorrow), evening))
        assertEquals("the event ends", at(today, 21), nextUpChange(listOf(overdue, meeting, tomorrow), evening))
        assertEquals("midnight", at(today.plusDays(1), 0), nextUpChange(listOf(overdue, tomorrow), evening))
    }

    @Test
    fun theAlarmHasAKeyNoReminderUses() {
        assertEquals(-1L, NextUpItem.Alarm(at(today, 6)).key)
    }

    @Test
    fun calendarEventsComeBetweenTheRemindersByTimeWithKeysOfTheirOwn() {
        val call = reminder(2, "call", at(today, 17, 30))
        val meeting = WidgetEvent(40, "team", at(today, 11), at(today, 12))
        // Two occurrences of one repeating event: the same id, so the keys come from their place.
        val standup = WidgetEvent(41, "standup", at(today.plusDays(1), 9), at(today.plusDays(1), 9, 15))
        val again = WidgetEvent(41, "standup", at(today.plusDays(2), 9), at(today.plusDays(2), 9, 15))

        val items = nextUpItems(listOf(call), alarm = null, events = listOf(meeting, standup, again))

        assertEquals(
            listOf(
                NextUpItem.Event(40, "team", at(today, 11), at(today, 12), key = -2),
                NextUpItem.Task(2, "call", at(today, 17, 30)),
                NextUpItem.Event(41, "standup", at(today.plusDays(1), 9), at(today.plusDays(1), 9, 15), key = -3),
                NextUpItem.Event(41, "standup", at(today.plusDays(2), 9), at(today.plusDays(2), 9, 15), key = -4),
            ),
            items,
        )
        assertEquals(items.size, items.map { it.key }.toSet().size)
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
        val archive = listOf(notes[2].copy(id = 7, archivedAt = 1))
        assertEquals("archived since", listOf(7L, 1L, 2L, 3L), notes.chosen(7, archive).map { it.id })
        assertEquals("not chosen", listOf(1L, 2L, 3L), notes.chosen(null, archive).map { it.id })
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

    @Test
    fun theSuggestionsWidgetShowsTheRankingsBestEightWithTheirReasons() {
        val ranked = SuggestionRanker().rank(at(today, 8, 30), zone, history = emptyList())

        val tiles = ranked.forWidget()

        assertEquals(SuggestionsWidget.MAX_ACTIONS, tiles.size)
        assertEquals(ranked.take(SuggestionsWidget.MAX_ACTIONS).map { it.id }, tiles.map { it.id })
        val agenda = tiles.single { it.id == ActionCatalog.AGENDA }
        assertEquals(OzerIcons.Agenda, agenda.icon)
        assertTrue(agenda.why, "שעות הבוקר" in agenda.why)
        // TalkBack reads why after the label: the launcher keeps long press for itself.
        assertEquals("סדר היום. ${agenda.why}", agenda.description())
    }

    @Test
    fun theSuggestionsWidgetShowsEachRequestOnce() {
        val battery = ActionDoes.Say("כמה סוללה נשארה?")
        val ranked = listOf(
            RankedSuggestion(Action("battery", "סוללה", "battery", battery), score = 2.0, reasons = emptyList()),
            RankedSuggestion(Action("say:כמה סוללה נשארה", "סוללה", "battery.status", battery), 1.0, emptyList()),
        )

        val tiles = ranked.forWidget()

        assertEquals(listOf("battery"), tiles.map { it.id })
        assertEquals("סוללה", tiles.single().description())
    }

    @Test
    fun `the Hebrew date shows candle lighting when it is near, else the next zman`() {
        val candles = LocalDateTime.of(2026, 12, 18, 15, 57) // Friday
        val midday = Zman("חצות היום", today.atTime(11, 38))
        val day = HebrewDayInfo(today, "ו׳", "טבת", "תשפ״ז", candleLighting = candles, nextZman = midday)
        assertEquals(SideTime.Next("חצות היום", today.atTime(11, 38)), SideTime.of(day, today))
        // On Thursday and Friday, candle lighting.
        assertEquals(SideTime.Candles(candles), SideTime.of(day, today.plusDays(1)))
        assertEquals(SideTime.Candles(candles), SideTime.of(day, today.plusDays(2)))
        // After nightfall nothing is left of the day: the coming candle lighting.
        assertEquals(SideTime.Candles(candles), SideTime.of(day.copy(nextZman = null), today))
        assertNull(SideTime.of(day.copy(nextZman = null, candleLighting = null), today))
    }

    /** A list has a widget of its own; in the widgets of the notes it is read. */
    @Test
    fun aListInANoteWidgetIsReadWithTheCheckedOnesLast() {
        val rows = listOf(
            NoteItem(id = 1, noteId = 5, text = "חלב", quantity = "×2", done = true, position = 0),
            NoteItem(id = 2, noteId = 5, text = "לחם", position = 1),
        )
        val list = note(5).copy(checklist = true, body = "למכולת")
        assertEquals("למכולת\n• לחם\n✓ 2 חלב", list.asRead(rows).body)
        assertEquals("a note is as it is", note(6), note(6).asRead(emptyList()))
    }

    @Test
    fun aNoteWidgetWithoutAChoiceShowsANoteBeforeAList() {
        val list = note(5, pinned = true).copy(checklist = true)
        assertEquals(6L, listOf(list, note(6)).chosen(null).first().id)
        assertEquals("the one that was chosen", 5L, listOf(list, note(6)).chosen(5).first().id)
        assertEquals("there is nothing else", 5L, listOf(list).chosen(null).first().id)
        assertEquals("beside it too", listOf(6L, 7L, 5L), listOf(list, note(6), note(7)).chosen(null).map { it.id })
        assertEquals(listOf(7L, 6L, 5L), listOf(list, note(6), note(7)).from(NotesSource.PINNED).map { it.id })
    }
}
