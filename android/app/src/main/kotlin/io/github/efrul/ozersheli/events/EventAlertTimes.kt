package io.github.efrul.ozersheli.events

import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.ui.calendar.CalendarModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** An alert of [event] for its day [day], that comes at [at]. */
data class EventAlert(val event: CalendarEvent, val day: LocalDate, val at: Instant) {
    /** When the event is over, and there is nothing left to alert about. */
    fun over(zone: ZoneId): Instant {
        if (event.allDay) return day.plusDays(1).atStartOfDay(zone).toInstant()
        val entry = entryOf(event, day, zone)
        // One without an end is still worth telling about a while after it started.
        val end = if (entry.end == null) entry.beginMillis + UNTIL_LATE_MS else entry.endMillis
        return Instant.ofEpochMilli(end)
    }

    private companion object {
        const val UNTIL_LATE_MS = 60 * 60_000L
    }
}

/**
 * When the alerts of the calendar's events come: so many minutes before the hour an event starts on each of its days,
 * or before the midnight an all-day one starts at (a negative number is after it: "באותו יום, ב-09:00"). The clock on
 * the wall counts, so that "יום לפני" is at the same hour also when the clock moves in between.
 */
object EventAlertTimes {
    /** Every yearly event has a day within it, by the Hebrew calendar too. */
    private const val AHEAD_DAYS = 400L
    private const val SOON_DAYS = 8L

    /** The alerts of [events] that come after [after] and until [until], the soonest first. */
    fun between(events: List<CalendarEvent>, after: Instant, until: Instant, zone: ZoneId): List<EventAlert> =
        events.flatMap { event -> of(event, after, until, zone) }.sortedBy { it.at }

    /** The first alert of [events] after [after], or null when none of them has another. */
    fun next(events: List<CalendarEvent>, after: Instant, zone: ZoneId): EventAlert? =
        listOf(SOON_DAYS, AHEAD_DAYS).firstNotNullOfOrNull { days ->
            between(events, after, after.atZone(zone).plusDays(days).toInstant(), zone).firstOrNull()
        }

    private fun of(event: CalendarEvent, after: Instant, until: Instant, zone: ZoneId): List<EventAlert> {
        val time = if (event.allDay) {
            LocalTime.MIDNIGHT
        } else {
            Instant.ofEpochMilli(event.startAt).atZone(zone).toLocalTime()
        }
        return event.alerts.flatMap { minutes ->
            fun day(at: Instant) = at.atZone(zone).toLocalDateTime().plusMinutes(minutes.toLong()).toLocalDate()
            CalendarModel.occurrences(listOf(event), day(after), day(until).plusDays(1), zone).keys
                .map { day ->
                    EventAlert(event, day, day.atTime(time).minusMinutes(minutes.toLong()).atZone(zone).toInstant())
                }
                .filter { it.at > after && it.at <= until }
        }
    }
}
