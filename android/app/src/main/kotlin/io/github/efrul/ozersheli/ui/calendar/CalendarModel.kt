package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.builtins.EventDates
import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewMonths
import io.github.efrul.ozersheli.data.model.CalendarEvent
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Which calendar's month the month view shows: it sets where the month starts and ends, and which date is large. */
enum class MonthBasis { GREGORIAN, HEBREW }

/** A dot under a day: an event, or one in the other colour for a Hebrew date, a holiday or a fast. */
enum class DayMark { EVENT, HEBREW }

/** A day of the month view, with both its dates. [inMonth] is false for the days of the months around it. */
data class CalendarDay(
    val date: LocalDate,
    val gregorian: String,
    val hebrew: String,
    val inMonth: Boolean,
    val marks: List<DayMark> = emptyList(),
) {
    val isShabbat: Boolean get() = date.dayOfWeek == DayOfWeek.SATURDAY
}

/** The month view: its title in both calendars, and its weeks, Sunday first. */
data class CalendarMonth(
    val basis: MonthBasis,
    val anchor: LocalDate,
    val title: String,
    val subtitle: String,
    val weeks: List<List<CalendarDay>>,
) {
    val first: LocalDate get() = weeks.first().first().date
    val last: LocalDate get() = weeks.last().last().date
}

/** Where a line of the day list comes from: our calendar, the phone's, a reminder, or the Hebrew calendar. */
enum class EntrySource { OURS, DEVICE, REMINDER, HOLIDAY, SHABBAT }

/**
 * A line of the day list: [time] null for one all day, [until] its end when it has one. [repeat] is our event's
 * repeat (`EventRepeat` name), and [id] our event's, the phone's event or the reminder's id.
 */
data class DayEntry(
    val title: String,
    val source: EntrySource,
    val time: LocalTime? = null,
    val until: LocalTime? = null,
    val hebrew: Boolean = false,
    val repeat: String? = null,
    val id: Long = 0,
    val beginMillis: Long = 0,
    val endMillis: Long = 0,
)

object CalendarModel {
    private val HEBREW = Locale.forLanguageTag("he")

    /** The month of [basis] that [anchor] is in, with the marks of [marks] on its days. */
    fun month(
        basis: MonthBasis,
        anchor: LocalDate,
        dates: HebrewDates,
        marks: (LocalDate) -> List<DayMark> = { emptyList() },
    ): CalendarMonth {
        val range = range(basis, anchor)
        val start = range.start.minusDays(range.start.dayOfWeek.value % 7L)
        val end = range.endInclusive.plusDays(6L - range.endInclusive.dayOfWeek.value % 7L)
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.map { date ->
            CalendarDay(
                date = date,
                gregorian = date.dayOfMonth.toString(),
                hebrew = dates.number(HebrewDateParts.of(date).day),
                inMonth = date in range,
                marks = marks(date).take(MAX_MARKS),
            )
        }.toList()
        val gregorian = gregorianTitle(range)
        val hebrew = hebrewTitle(range, dates)
        return CalendarMonth(
            basis = basis,
            anchor = range.start,
            title = if (basis == MonthBasis.GREGORIAN) gregorian else hebrew,
            subtitle = if (basis == MonthBasis.GREGORIAN) hebrew else gregorian,
            weeks = days.chunked(DAYS_IN_WEEK),
        )
    }

    /** The first and last day of the month of [basis] that [anchor] is in. */
    fun range(basis: MonthBasis, anchor: LocalDate): ClosedRange<LocalDate> = when (basis) {
        MonthBasis.GREGORIAN -> YearMonth.from(anchor).let { it.atDay(1)..it.atEndOfMonth() }
        MonthBasis.HEBREW -> HebrewMonths.of(anchor)
    }

    /** The first day of the month [months] months after (or before) the one [anchor] is in. */
    fun move(basis: MonthBasis, anchor: LocalDate, months: Int): LocalDate {
        var day = range(basis, anchor).start
        repeat(kotlin.math.abs(months)) {
            day = when (basis) {
                MonthBasis.GREGORIAN -> if (months > 0) day.plusMonths(1) else day.minusMonths(1)
                MonthBasis.HEBREW -> if (months > 0) HebrewMonths.next(day) else HebrewMonths.previous(day)
            }
        }
        return day
    }

    /** "דצמבר 2026", or "דצמבר 2026–ינואר 2027" for a Hebrew month over two. */
    fun gregorianTitle(range: ClosedRange<LocalDate>): String {
        val start = YearMonth.from(range.start)
        val end = YearMonth.from(range.endInclusive)
        fun name(month: YearMonth) = month.month.getDisplayName(TextStyle.FULL_STANDALONE, HEBREW)
        return when {
            start == end -> "${name(start)} ${start.year}"
            start.year == end.year -> "${name(start)}–${name(end)} ${end.year}"
            else -> "${name(start)} ${start.year}–${name(end)} ${end.year}"
        }
    }

    /** "טבת תשפ״ז", or "כסלו–טבת תשפ״ז" for a Gregorian month over two. */
    fun hebrewTitle(range: ClosedRange<LocalDate>, dates: HebrewDates): String {
        val start = HebrewDateParts.of(range.start).year
        val end = HebrewDateParts.of(range.endInclusive).year
        val first = dates.month(range.start)
        val last = dates.month(range.endInclusive)
        return when {
            first == last -> "$first ${dates.year(end)}"
            start == end -> "$first–$last ${dates.year(end)}"
            else -> "$first ${dates.year(start)}–$last ${dates.year(end)}"
        }
    }

    /** The days in [from, until) that each of [events] falls on, by its repeat. */
    fun occurrences(
        events: List<CalendarEvent>,
        from: LocalDate,
        until: LocalDate,
        zone: ZoneId,
    ): Map<LocalDate, List<CalendarEvent>> {
        val byDay = mutableMapOf<LocalDate, MutableList<CalendarEvent>>()
        for (event in events) {
            val first = Instant.ofEpochMilli(event.startAt).atZone(zone).toLocalDate()
            val days = EventDates.between(
                first = first,
                repeat = event.repeat.name,
                from = from,
                until = until,
                hebrewDay = event.hebrewDay,
                hebrewMonth = event.hebrewMonth,
                rule = event.hebrewRule,
            )
            days.forEach { byDay.getOrPut(it) { mutableListOf() } += event }
        }
        return byDay
    }

    /** A line of the day list for our [event]. */
    fun entry(event: CalendarEvent, zone: ZoneId): DayEntry {
        val start = Instant.ofEpochMilli(event.startAt).atZone(zone).toLocalTime()
        val end = event.endAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
        return DayEntry(
            title = event.title,
            source = EntrySource.OURS,
            time = start.takeIf { !event.allDay },
            until = end.takeIf { !event.allDay && it != start },
            hebrew = event.dateBasis == CalendarEvent.BASIS_HEBREW,
            repeat = event.repeat.name,
            id = event.id,
        )
    }

    /**
     * [time] on [day] at a place whose zmanim are in [placeZone], as the clock shows it in [zone]: candle lighting in
     * Jerusalem on a phone abroad is at another hour there.
     */
    fun localTime(day: LocalDate, time: LocalTime, placeZone: ZoneId, zone: ZoneId): LocalTime =
        day.atTime(time).atZone(placeZone).withZoneSameInstant(zone).toLocalTime()

    /** The day list, all-day lines first and then by time. */
    fun sorted(entries: List<DayEntry>): List<DayEntry> =
        entries.sortedWith(compareBy<DayEntry>({ it.time != null }, { it.time }, { it.source.ordinal }))

    private const val DAYS_IN_WEEK = 7
    private const val MAX_MARKS = 3
}
