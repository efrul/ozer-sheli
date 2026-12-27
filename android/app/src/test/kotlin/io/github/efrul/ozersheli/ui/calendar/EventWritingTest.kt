package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.nlu.slots.SaidWhen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** A new event whose name says when it is, beside what is chosen by hand (docs/design/screens.md §14). */
class EventWritingTest {
    private val now = LocalDateTime.of(2026, 12, 22, 19, 30)

    /** The day that was selected in the calendar. */
    private val selected = LocalDate.of(2026, 12, 30)
    private val evening = LocalTime.of(19, 0)
    private val new = EventWriting(newEvent(selected, CalendarSettings(), evening))

    private fun EventWriting.typed(line: String) = changed(shown.copy(title = line)).copy(said = SaidWhen.of(line, now))

    @Test
    fun `the line sets the day and the hour, and an hour alone keeps the selected day`() {
        val both = new.typed("פגישה עם דני מחר בשתיים").shown
        assertEquals(LocalDate.of(2026, 12, 23), both.date)
        assertEquals(LocalTime.of(14, 0), both.start)
        assertEquals("the title is the line that is typed", "פגישה עם דני מחר בשתיים", both.title)
        val hour = new.typed("פגישה עם דני מחמש עד שבע").shown
        assertEquals(selected, hour.date)
        assertEquals(LocalTime.of(17, 0) to LocalTime.of(19, 0), hour.start to hour.end)
    }

    @Test
    fun `what leaves the line goes back to what it was`() {
        val meeting = new.typed("פגישה מחר בשתיים")
        assertEquals(new.shown.copy(title = "פגישה"), meeting.typed("פגישה").shown)
    }

    @Test
    fun `a day or an hour chosen by hand stays, and leaves the rest to the line`() {
        val said = new.typed("פגישה מחר בשתיים")
        val chosen = LocalDate.of(2027, 1, 3)
        val moved = said.changed(said.shown.copy(date = chosen))
        assertEquals(chosen, moved.shown.date)
        assertEquals("the hour is still what was said", LocalTime.of(14, 0), moved.shown.start)
        val again = moved.typed("פגישה מחר בארבע").shown
        assertEquals(chosen, again.date)
        assertEquals(LocalTime.of(16, 0), again.start)
        val hour = said.changed(startingAt(said.shown, LocalTime.of(10, 0))).typed("פגישה מחרתיים בשתיים").shown
        assertEquals(LocalTime.of(10, 0), hour.start)
        assertEquals(LocalDate.of(2026, 12, 24), hour.date)
    }

    @Test
    fun `a whole day has the alert of its morning, and only while it is said`() {
        val whole = new.typed("כנס מחר כל היום")
        assertTrue(whole.shown.allDay)
        assertEquals(listOf(-540), whole.shown.alerts)
        val timed = whole.typed("כנס מחר בתשע")
        assertFalse(timed.shown.allDay)
        assertEquals(listOf(30), timed.shown.alerts)
        val own = whole.changed(whole.shown.copy(alerts = emptyList())).typed("כנס מחר")
        assertTrue("alerts that were taken away stay away", own.shown.alerts.isEmpty())
    }

    @Test
    fun `a date in a calendar is by it, and repeats by it`() {
        val yearly = new.typed("אזכרה לסבא כל שנה בי״ז בתמוז").shown
        assertTrue(yearly.hebrew)
        assertEquals("HEBREW_YEARLY", yearly.repeat)
        val birthday = new.typed("יום הולדת לנועה 15.1 כל שנה")
        assertFalse(birthday.shown.hebrew)
        assertEquals("YEARLY", birthday.shown.repeat)
        val switched = birthday.changed(withBasis(birthday.shown, hebrew = true)).shown
        assertEquals("by hand, by the Hebrew date", "HEBREW_YEARLY", switched.repeat)
        assertEquals("WEEKLY", new.typed("חוג ציור כל יום שלישי בחמש").shown.repeat)
        assertEquals("DAILY", new.typed("לקחת כדור כל יום בשמונה").shown.repeat)
    }

    @Test
    fun `the last day of every month is on it`() {
        val typed = new.typed("סגירת קופה בסוף כל חודש").shown
        assertEquals("MONTH_END", typed.repeat)
        assertEquals(LocalDate.of(2026, 12, 31), typed.date)
        val chosen = new.changed(new.shown.copy(repeat = "HEBREW_MONTH_END")).shown
        assertEquals(LocalDate.of(2027, 1, 8), chosen.date)
    }

    @Test
    fun `an event that is there already has only a name`() {
        val saved = EventWriting(new.draft.copy(id = 7, title = "ארוחה מחר"))
        assertNull(saved.said)
        assertEquals(selected, saved.changed(saved.shown.copy(title = "ארוחה מחר בשתיים")).shown.date)
    }
}
