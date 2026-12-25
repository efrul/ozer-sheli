package io.github.efrul.ozersheli.events

import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.ui.calendar.EventDraft
import io.github.efrul.ozersheli.ui.calendar.eventOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** When the alerts of events come (ADR-0020). */
class EventAlertTimesTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = LocalDate.of(2026, 12, 22)

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun event(
        date: LocalDate,
        vararg alerts: Int,
        time: LocalTime? = LocalTime.of(10, 0),
        repeat: String = "NONE",
        hebrew: Boolean = false,
    ): CalendarEvent = eventOf(
        EventDraft(
            title = "אירוע",
            hebrew = hebrew,
            date = date,
            allDay = time == null,
            start = time ?: LocalTime.of(19, 0),
            repeat = repeat,
            alerts = alerts.toList(),
        ),
        stored = null,
        zone = zone,
    ).copy(id = 1)

    private fun next(event: CalendarEvent, after: String) =
        EventAlertTimes.next(listOf(event), at(after), zone)?.at?.atZone(zone)?.toLocalDateTime()?.toString()

    @Test
    fun `each alert of an event comes so long before it`() {
        val event = event(today.plusDays(2), 30, 1440)
        assertEquals("2026-12-23T10:00", next(event, "2026-12-22T09:00"))
        assertEquals("2026-12-24T09:30", next(event, "2026-12-23T10:00"))
        assertNull("both passed", next(event, "2026-12-24T09:30"))
    }

    @Test
    fun `an event of the whole day alerts in its morning, or on the evening before it`() {
        val event = event(today.plusDays(1), -540, 240, time = null)
        assertEquals("2026-12-22T20:00", next(event, "2026-12-22T09:00"))
        assertEquals("2026-12-23T09:00", next(event, "2026-12-22T20:00"))
    }

    @Test
    fun `an event that repeats alerts before each of its days`() {
        val weekly = event(today, 60, repeat = "WEEKLY")
        assertEquals("2026-12-29T09:00", next(weekly, "2026-12-22T09:00"))
        val yearly = event(LocalDate.of(2026, 1, 15), 0, repeat = "HEBREW_YEARLY", hebrew = true) // כ״ו בטבת תשפ״ו
        assertEquals("2027-01-05T10:00", next(yearly, "2026-12-22T09:00"))
        assertEquals("the year after", "2028-01-25T10:00", next(yearly, "2027-01-05T10:00"))
    }

    @Test
    fun `a day before is the same hour on the clock, also when the clock moves`() {
        // The clock moves an hour on 2027-03-26 in Israel.
        val event = event(LocalDate.of(2027, 3, 26), 1440)
        assertEquals("2027-03-25T10:00", next(event, "2027-03-01T00:00"))
    }

    @Test
    fun `what came due is told in its order, and an event without an alert is not`() {
        val first = event(today, 0, time = LocalTime.of(10, 0))
        val second = event(today, 180, time = LocalTime.of(12, 0)).copy(id = 2)
        val silent = event(today).copy(id = 3)
        val due = EventAlertTimes.between(
            listOf(first, second, silent),
            at("2026-12-22T08:00"),
            at("2026-12-22T11:00"),
            zone,
        )
        assertEquals(listOf(2L, 1L), due.map { it.event.id })
        assertNull(EventAlertTimes.next(listOf(silent), at("2026-12-22T08:00"), zone))
    }

    @Test
    fun `an event is over at its end, an hour after its start without one, and at midnight for the whole day`() {
        fun over(event: CalendarEvent) =
            EventAlert(event, today, Instant.EPOCH).over(zone).atZone(zone).toLocalDateTime().toString()
        assertEquals("2026-12-22T11:00", over(event(today)))
        assertEquals("2026-12-22T12:30", over(event(today).copy(endAt = at("2026-12-22T12:30").toEpochMilli())))
        assertEquals("2026-12-23T00:00", over(event(today, time = null)))
    }
}
