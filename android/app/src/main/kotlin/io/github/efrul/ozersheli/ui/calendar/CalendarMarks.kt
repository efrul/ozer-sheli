package io.github.efrul.ozersheli.ui.calendar

import android.content.Context
import android.content.SharedPreferences
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.model.CalendarEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * What a day of the month shows under its dates (U21), shared by the calendar screen and the month widget (U34): the
 * same events, reminders, phone events and holidays make the same dots on both. Moved here unchanged from
 * CalendarDestination.
 */

/** What the month has besides our events: the days with phone events, and the reminders, by day. */
internal data class MonthOthers(
    val deviceDays: Set<LocalDate> = emptySet(),
    val reminders: List<Pair<LocalDate, DayEntry>> = emptyList(),
)

/** The phone's events and the pending reminders from [from] until (not including) [until]. */
internal suspend fun monthOthers(graph: AppGraph, from: LocalDate, until: LocalDate, zone: ZoneId): MonthOthers {
    val calendar = graph.calendar
    val deviceDays = if (runCatching { calendar.canRead() }.getOrDefault(false)) {
        val days = mutableSetOf<LocalDate>()
        var day = from
        while (day.isBefore(until)) {
            if (runCatching { calendar.events(day).isNotEmpty() }.getOrDefault(false)) days += day
            day = day.plusDays(1)
        }
        days
    } else {
        emptySet()
    }
    val reminders = graph.reminders.between(dayStart(from, zone), dayStart(until, zone)).filter { !it.done }.map {
        val at = Instant.ofEpochMilli(it.triggerAt).atZone(zone)
        at.toLocalDate() to
            DayEntry(title = it.text, source = EntrySource.REMINDER, time = at.toLocalTime(), id = it.id)
    }
    return MonthOthers(deviceDays, reminders)
}

/** The dots of [day]: one for each of our events on it, and one for phone events, reminders and a holiday. */
internal fun dayMarks(
    day: LocalDate,
    ours: List<CalendarEvent>,
    others: MonthOthers,
    dates: HebrewDates,
): List<DayMark> = ours.map { if (it.dateBasis == CalendarEvent.BASIS_HEBREW) DayMark.HEBREW else DayMark.EVENT } +
    listOfNotNull(
        DayMark.EVENT.takeIf { day in others.deviceDays },
        DayMark.EVENT.takeIf { others.reminders.any { it.first == day } },
        DayMark.HEBREW.takeIf { dates.holiday(day) != null },
    )

internal fun dayStart(day: LocalDate, zone: ZoneId): Instant = day.atStartOfDay(zone).toInstant()

/**
 * The month of [today] as the calendar shows it, with its dots, in the kind of month (Gregorian or Hebrew) last chosen
 * on the calendar screen: for the month widget, which reads it when it is drawn.
 */
suspend fun AppGraph.markedMonth(today: LocalDate): CalendarMonth {
    val basis = CalendarPrefs.basis(CalendarPrefs.of(context))
    val dates = HebrewDates(zmanimPlace().inIsrael)
    val zone = clock.zone
    val shown = CalendarModel.month(basis, today, dates)
    val from = shown.first
    val until = shown.last.plusDays(1)
    val byDay = CalendarModel.occurrences(
        events.between(dayStart(from, zone), dayStart(until, zone)),
        from,
        until,
        zone,
    )
    val others = monthOthers(this, from, until, zone)
    return CalendarModel.month(basis, today, dates) { day -> dayMarks(day, byDay[day].orEmpty(), others, dates) }
}

/** Where the calendar keeps the kind of month last chosen, so it opens, and the widget draws, the same one. */
internal object CalendarPrefs {
    private const val PREFS = "calendar"
    private const val BASIS = "month_basis"

    fun of(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun basis(prefs: SharedPreferences): MonthBasis =
        MonthBasis.entries.firstOrNull { it.name == prefs.getString(BASIS, null) } ?: MonthBasis.GREGORIAN

    fun setBasis(prefs: SharedPreferences, basis: MonthBasis) = prefs.edit().putString(BASIS, basis.name).apply()
}
