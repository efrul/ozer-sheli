package io.github.efrul.ozersheli.events

import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.ui.calendar.CalendarModel
import io.github.efrul.ozersheli.ui.calendar.dayStart
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The events of a day from both calendars (ADR-0020): the assistant's own, which need no permission and no account, and
 * the phone's, when it may be read and "האירועים של יומן הטלפון" is on. What "מה יש לי מחר ביומן", "הבא בתור" and the
 * morning's summary read. An event written in both is told once, ours.
 */
class AllEvents(
    private val own: EventsRepository,
    private val phone: CalendarSource,
    private val settings: suspend () -> CalendarSettings,
    private val zone: () -> ZoneId,
) : CalendarSource {
    /** Always: our own calendar is there. */
    override fun canRead(): Boolean = true

    override suspend fun events(day: LocalDate): List<CalendarEntry> {
        val zone = zone()
        val next = day.plusDays(1)
        val ours = CalendarModel
            .occurrences(own.between(dayStart(day, zone), dayStart(next, zone)), day, next, zone)[day].orEmpty()
            .map { entryOf(it, day, zone) }
        val theirs = if (settings().deviceEvents && phone.canRead()) phone.events(day) else emptyList()
        return (ours + theirs.filterNot { event -> ours.any { it.isSame(event) } })
            .sortedWith(compareBy({ !it.allDay }, { it.start }))
    }

    /** Both are asked once for all the days. */
    override suspend fun daysWithEvents(from: LocalDate, until: LocalDate): Set<LocalDate> =
        daysWith(from, until) { true }

    override suspend fun daysWith(from: LocalDate, until: LocalDate, wanted: (String) -> Boolean): Set<LocalDate> {
        val zone = zone()
        val ours = CalendarModel
            .occurrences(
                own.between(dayStart(from, zone), dayStart(until, zone)).filter { wanted(it.title) },
                from,
                until,
                zone,
            ).keys
        val theirs = if (settings().deviceEvents && phone.canRead()) phone.daysWith(from, until, wanted) else emptySet()
        return ours + theirs
    }

    private fun CalendarEntry.isSame(other: CalendarEntry) =
        title.trim() == other.title.trim() && allDay == other.allDay && (allDay || start == other.start)
}

/** Our [event] as it falls on [day]. */
internal fun entryOf(event: CalendarEvent, day: LocalDate, zone: ZoneId): CalendarEntry {
    val first = Instant.ofEpochMilli(event.startAt).atZone(zone)
    val start = day.atTime(if (event.allDay) LocalTime.MIDNIGHT else first.toLocalTime())
    val begin = start.atZone(zone).toInstant()
    // A repeating event keeps its length on each of its days.
    val length = event.endAt?.let { Duration.ofMillis(it - event.startAt) } ?: Duration.ZERO
    val end = begin.plus(length)
    return CalendarEntry(
        title = event.title,
        start = start,
        end = end.atZone(zone).toLocalDateTime().takeIf { !event.allDay && !length.isZero },
        allDay = event.allDay,
        location = event.location,
        eventId = event.id,
        beginMillis = begin.toEpochMilli(),
        endMillis = end.toEpochMilli(),
        own = true,
    )
}
