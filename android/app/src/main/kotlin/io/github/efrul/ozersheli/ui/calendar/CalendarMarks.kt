package io.github.efrul.ozersheli.ui.calendar

import android.content.Context
import android.content.SharedPreferences
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * What a day of the month shows under its dates (U21), shared by the calendar screen and the month widget (U34): the
 * same events, reminders and phone events make the same marks on both.
 */

/** What the month has besides our events: the days with phone events, and the reminders, by day. */
internal data class MonthOthers(
    val deviceDays: Set<LocalDate> = emptySet(),
    val reminders: List<Pair<LocalDate, DayEntry>> = emptyList(),
)

/** The phone's events and the pending reminders from [from] until (not including) [until], as [shown] says. */
internal suspend fun monthOthers(
    graph: AppGraph,
    from: LocalDate,
    until: LocalDate,
    zone: ZoneId,
    shown: CalendarSettings,
): MonthOthers {
    val calendar = graph.phoneCalendar
    val deviceDays = if (shown.deviceEvents && runCatching { calendar.canRead() }.getOrDefault(false)) {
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
    if (!shown.reminders) return MonthOthers(deviceDays)
    val reminders = graph.reminders.between(dayStart(from, zone), dayStart(until, zone)).filter { !it.done }.map {
        val at = Instant.ofEpochMilli(it.triggerAt).atZone(zone)
        at.toLocalDate() to
            DayEntry(title = it.text, source = EntrySource.REMINDER, time = at.toLocalTime(), id = it.id)
    }
    return MonthOthers(deviceDays, reminders)
}

/** The marks of [day]: one for each of our events on it, and one for the phone's events and one for reminders. */
internal fun dayMarks(day: LocalDate, ours: List<CalendarEvent>, others: MonthOthers): List<DayMark> =
    ours.map { if (it.dateBasis == CalendarEvent.BASIS_HEBREW) DayMark.HEBREW else DayMark.EVENT } +
        listOfNotNull(
            DayMark.DEVICE.takeIf { day in others.deviceDays },
            DayMark.REMINDER.takeIf { others.reminders.any { it.first == day } },
        )

internal fun dayStart(day: LocalDate, zone: ZoneId): Instant = day.atStartOfDay(zone).toInstant()

/**
 * The month of [today] as the calendar shows it, with its dots, in the kind of month (Gregorian or Hebrew) last chosen
 * on the calendar screen: for the month widget, which reads it when it is drawn.
 */
suspend fun AppGraph.markedMonth(today: LocalDate, settings: CalendarSettings): CalendarMonth {
    val basis = CalendarPrefs.basis(CalendarPrefs.of(context), settings.dates)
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
    val others = monthOthers(this, from, until, zone, settings)
    return CalendarModel.month(basis, today, dates) { day -> dayMarks(day, byDay[day].orEmpty(), others) }
}

/** Where the calendar keeps the kind of month last chosen, so it opens, and the widget draws, the same one. */
internal object CalendarPrefs {
    private const val PREFS = "calendar"
    private const val BASIS = "month_basis"

    fun of(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The month last chosen, Hebrew at first; a calendar that shows one kind of dates has only its month. */
    fun basis(prefs: SharedPreferences, shown: CalendarDates): MonthBasis = when (shown) {
        CalendarDates.HEBREW -> MonthBasis.HEBREW

        CalendarDates.GREGORIAN -> MonthBasis.GREGORIAN

        CalendarDates.BOTH ->
            MonthBasis.entries.firstOrNull { it.name == prefs.getString(BASIS, null) } ?: MonthBasis.HEBREW
    }

    fun setBasis(prefs: SharedPreferences, basis: MonthBasis) = prefs.edit().putString(BASIS, basis.name).apply()
}
