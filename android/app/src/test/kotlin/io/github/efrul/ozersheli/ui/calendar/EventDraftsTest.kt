package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What a new event starts with, and what is kept of its alerts, place and note (ADR-0020). */
class EventDraftsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val day = LocalDate.of(2026, 12, 22)
    private val settings = CalendarSettings()

    @Test
    fun `a new event has the alert of the settings, and a whole day the one of its morning`() {
        val timed = newEvent(day, settings, LocalTime.of(10, 0))
        assertFalse(timed.allDay)
        assertTrue("chosen by the Hebrew date", timed.hebrew)
        assertEquals(listOf(30), timed.alerts)
        val whole = newEvent(day, settings.copy(pickHebrew = false))
        assertTrue(whole.allDay)
        assertFalse(whole.hebrew)
        assertEquals(listOf(-540), whole.alerts)
        assertTrue(newEvent(day, settings.copy(alert = null), LocalTime.of(10, 0)).alerts.isEmpty())
    }

    @Test
    fun `an alert that does not fit the whole day moves to its morning and back`() {
        val timed = newEvent(day, settings.copy(alert = 60), LocalTime.of(10, 0))
        val whole = forWholeDay(timed, allDay = true, usual = 60)
        assertEquals(listOf(-540), whole.alerts)
        assertEquals(listOf(60), forWholeDay(whole, allDay = false, usual = 60).alerts)
        val none = timed.copy(alerts = emptyList())
        assertTrue("none stays none", forWholeDay(none, allDay = true, usual = 60).alerts.isEmpty())
    }

    @Test
    fun `alerts are added, changed and removed one by one, the earliest first`() {
        val one = emptyList<Int>().withAlert(null, 30)
        val two = one.withAlert(null, 1440)
        assertEquals(listOf(1440, 30), two)
        assertEquals("the same one is there once", two, two.withAlert(null, 30))
        assertEquals(listOf(1440, 60), two.withAlert(30, 60))
        assertEquals(listOf(30), two.withAlert(1440, null))
    }

    @Test
    fun `alerts, how they come, the place and the note are saved and read back`() {
        val draft = newEvent(day, settings, LocalTime.of(10, 0)).copy(
            title = "פגישה",
            alerts = listOf(1440, 30),
            alertStyle = AlertStyle.FULL,
            place = " קפה ג'ו ",
            note = "להביא מסמכים",
        )
        val event = eventOf(draft, stored = null, zone = zone)
        assertEquals("1440,30", event.reminders)
        assertEquals("קפה ג'ו", event.location)
        val back = draftOf(event, zone)
        assertEquals(draft.copy(place = "קפה ג'ו", savedDate = day), back)
        val empty = eventOf(draft.copy(alerts = emptyList(), alertStyle = null, place = " ", note = ""), event, zone)
        assertNull(empty.reminders)
        assertNull(empty.alertStyle)
        assertNull(empty.location)
        assertNull(empty.note)
    }
}
