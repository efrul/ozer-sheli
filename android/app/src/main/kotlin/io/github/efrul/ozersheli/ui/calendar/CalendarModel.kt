package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.builtins.EventDates
import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewMonths
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.platform.CalendarEntry
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Which calendar's month the month view shows: it sets where the month starts and ends, and which date is large. */
enum class MonthBasis { GREGORIAN, HEBREW }

/** A small bar under a day: one of our events, one of ours by a Hebrew date, the phone's calendar, or a reminder. */
enum class DayMark { EVENT, HEBREW, DEVICE, REMINDER }

/**
 * A day of the month view, with both its dates. [inMonth] is false for the days of the months around it, and [holiday]
 * is the holiday, the fast or the Rosh Chodesh it is.
 */
data class CalendarDay(
    val date: LocalDate,
    val gregorian: String,
    val hebrew: String,
    val inMonth: Boolean,
    val holiday: String? = null,
    val marks: List<DayMark> = emptyList(),
) {
    val isShabbat: Boolean get() = date.dayOfWeek == DayOfWeek.SATURDAY

    /** Marked in the month: a holiday or a fast. A plain Rosh Chodesh only has its name on the day itself. */
    val isHoliday: Boolean get() = holiday != null && !holiday.startsWith(ROSH_CHODESH)

    private companion object {
        const val ROSH_CHODESH = "ראש חודש"
    }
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

/** A month to pick: its [name], the months of the other calendar that it covers ([other]), and its [first] day. */
data class MonthOption(val name: String, val other: String, val first: LocalDate)

/** Where a line of the day list comes from: our calendar, the phone's, or a reminder. */
enum class EntrySource { OURS, DEVICE, REMINDER }

/**
 * A line of the day list: [time] null for one all day, [until] its end when it has one, [place] where it is. [repeat] is
 * the repeat of our event or of the reminder (the name in `EventRepeat` or `ReminderRepeat`), and [id] our event's, the
 * phone's event or the reminder's id. [goesOn] is one that began on a day before, and [endsLater] ends on one after.
 */
data class DayEntry(
    val title: String,
    val source: EntrySource,
    val time: LocalTime? = null,
    val until: LocalTime? = null,
    val repeat: String? = null,
    val id: Long = 0,
    val beginMillis: Long = 0,
    val endMillis: Long = 0,
    val place: String? = null,
    val goesOn: Boolean = false,
    val endsLater: Boolean = false,
) {
    /**
     * Whether it is behind at [now], as it falls on [day]: after its end, or after its hour when it has none. A reminder
     * is there for as long as it waits to be done, so its hour does not end it.
     */
    fun isOver(day: LocalDate, now: LocalDateTime): Boolean {
        val today = now.toLocalDate()
        return when {
            source == EntrySource.REMINDER -> false
            day != today -> day.isBefore(today)
            endsLater -> false
            until != null -> until <= now.toLocalTime()
            else -> time != null && time < now.toLocalTime().truncatedTo(ChronoUnit.MINUTES)
        }
    }

    /** Whether it has begun by [now] and has not ended. One of the whole day is not "now". */
    fun isOn(day: LocalDate, now: LocalDateTime): Boolean = day == now.toLocalDate() && (until != null || endsLater) &&
        (time == null || time <= now.toLocalTime()) && !isOver(day, now)
}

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
                holiday = dates.holiday(date),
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

    /**
     * [month] with the marks of [marks] on its days: the dates are not worked out again. A day whose marks are the same
     * stays the same object, so that on the screen only the other days are composed again.
     */
    fun marked(month: CalendarMonth, marks: (LocalDate) -> List<DayMark>): CalendarMonth {
        fun CalendarDay.marked(): CalendarDay {
            val of = marks(date).take(MAX_MARKS)
            return if (of == this.marks) this else copy(marks = of)
        }
        return month.copy(weeks = month.weeks.map { days -> days.map { it.marked() } })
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

    /** The place of the month of [basis] that [date] is in, among all of them in their order. */
    fun page(basis: MonthBasis, date: LocalDate): Int = when (basis) {
        MonthBasis.GREGORIAN -> date.year * MONTHS_IN_YEAR + date.monthValue - 1

        MonthBasis.HEBREW -> HebrewDateParts.of(date).let {
            monthsBefore(it.year) + HebrewDateParts.months(it.year).indexOf(it.month)
        }
    }

    /** The first day of the month of [basis] whose [page] this is. */
    fun at(basis: MonthBasis, page: Int): LocalDate = when (basis) {
        MonthBasis.GREGORIAN -> LocalDate.of(page.floorDiv(MONTHS_IN_YEAR), page.mod(MONTHS_IN_YEAR) + 1, 1)

        MonthBasis.HEBREW -> {
            // The year is this one or the one beside it.
            var year = (page * CYCLE_YEARS + CYCLE_MONTHS) / CYCLE_MONTHS
            while (monthsBefore(year) > page) year--
            while (monthsBefore(year + 1) <= page) year++
            HebrewDateParts(1, HebrewDateParts.months(year)[page - monthsBefore(year)], year).date
        }
    }

    /** The Hebrew months before Tishrei of [year], from the first year: 235 of them in every 19 years. */
    private fun monthsBefore(year: Int): Int = (CYCLE_MONTHS * year - CYCLE_MONTHS + 1).floorDiv(CYCLE_YEARS)

    /** The year of [basis] that [date] is in. */
    fun year(basis: MonthBasis, date: LocalDate): Int =
        if (basis == MonthBasis.HEBREW) HebrewDateParts.of(date).year else date.year

    /** "תשפ״ז" or "2026". */
    fun yearTitle(basis: MonthBasis, year: Int, dates: HebrewDates): String =
        if (basis == MonthBasis.HEBREW) dates.year(year) else year.toString()

    /** The months of [year] in the calendar of [basis], to pick from. */
    fun months(basis: MonthBasis, year: Int, dates: HebrewDates): List<MonthOption> {
        fun gregorian(date: LocalDate) = date.month.getDisplayName(TextStyle.SHORT_STANDALONE, HEBREW)
        val firsts = when (basis) {
            MonthBasis.GREGORIAN -> (1..MONTHS_IN_YEAR).map { LocalDate.of(year, it, 1) }
            MonthBasis.HEBREW -> HebrewDateParts.months(year).map { HebrewDateParts(1, it, year).date }
        }
        return firsts.map { first ->
            val last = range(basis, first).endInclusive
            val hebrew = basis == MonthBasis.HEBREW
            val other = listOf(first, last).map { if (hebrew) gregorian(it) else dates.month(it) }.distinct()
            MonthOption(
                name = if (hebrew) {
                    dates.month(first)
                } else {
                    first.month.getDisplayName(TextStyle.FULL_STANDALONE, HEBREW)
                },
                other = other.joinToString("–"),
                first = first,
            )
        }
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
            repeat = event.repeat.name,
            id = event.id,
            place = event.location?.trim()?.ifEmpty { null },
        )
    }

    /** A line for [event], of the phone's calendar or ours, as it falls on [day]. */
    fun entry(event: CalendarEntry, day: LocalDate): DayEntry = DayEntry(
        title = event.title.trim(),
        source = if (event.own) EntrySource.OURS else EntrySource.DEVICE,
        time = event.start.toLocalTime().takeIf { !event.allDay && event.start.toLocalDate() == day },
        until = event.end?.takeIf { !event.allDay && it.toLocalDate() == day }?.toLocalTime(),
        id = event.eventId,
        beginMillis = event.beginMillis,
        endMillis = event.endMillis,
        place = event.location?.trim()?.ifEmpty { null },
        goesOn = event.start.toLocalDate().isBefore(day),
        endsLater = !event.allDay && event.end?.toLocalDate()?.isAfter(day) == true,
    )

    /** A line for [reminder] when it comes at [at]. */
    fun entry(reminder: Reminder, at: Instant, zone: ZoneId): DayEntry = DayEntry(
        title = reminder.text,
        source = EntrySource.REMINDER,
        time = at.atZone(zone).toLocalTime(),
        repeat = reminder.repeat.name,
        id = reminder.id,
        beginMillis = at.toEpochMilli(),
        endMillis = at.toEpochMilli(),
    )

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
    private const val MONTHS_IN_YEAR = 12
    private const val CYCLE_YEARS = 19
    private const val CYCLE_MONTHS = 235
    private const val MAX_MARKS = 3
}
