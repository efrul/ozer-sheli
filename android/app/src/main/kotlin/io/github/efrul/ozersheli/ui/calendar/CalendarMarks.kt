package io.github.efrul.ozersheli.ui.calendar

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.widgets.WidgetDay
import io.github.efrul.ozersheli.widgets.WidgetMark
import io.github.efrul.ozersheli.widgets.WidgetMonth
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
        runCatching { calendar.daysWithEvents(from, until) }.getOrDefault(emptySet())
    } else {
        emptySet()
    }
    if (!shown.reminders) return MonthOthers(deviceDays)
    val reminders = graph.reminders.between(dayStart(from, zone), dayStart(until, zone)).filter { !it.done }.map {
        val at = Instant.ofEpochMilli(it.triggerAt)
        at.atZone(zone).toLocalDate() to CalendarModel.entry(it, at, zone)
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
 * The month that is [offset] months from the one of [today] as the calendar shows it, with its marks, in the kind of
 * month (Gregorian or Hebrew) last chosen on the calendar screen: for the month widget, which reads it when it is drawn.
 */
suspend fun AppGraph.markedMonth(today: LocalDate, settings: CalendarSettings, offset: Int = 0): CalendarMonth {
    val basis = CalendarPrefs.basis(CalendarPrefs.of(context), settings.dates)
    val dates = HebrewDates(zmanimPlace().inIsrael)
    val zone = clock.zone
    val shown = CalendarModel.month(basis, CalendarModel.move(basis, today, offset), dates)
    val from = shown.first
    val until = shown.last.plusDays(1)
    val byDay = CalendarModel.occurrences(
        events.between(dayStart(from, zone), dayStart(until, zone)),
        from,
        until,
        zone,
    )
    val others = monthOthers(this, from, until, zone, settings)
    return CalendarModel.marked(shown) { day -> dayMarks(day, byDay[day].orEmpty(), others) }
}

/** This month as the month widget draws it, with the dates of [shown]: the same dates, fills and marks as here. */
internal fun CalendarMonth.forWidget(shown: CalendarDates, resources: Resources): WidgetMonth {
    val hebrew = basis == MonthBasis.HEBREW
    val both = shown == CalendarDates.BOTH
    return WidgetMonth(
        title = title,
        subtitle = subtitle.takeIf { both },
        first = anchor,
        weeks = weeks.map { week ->
            week.map { day ->
                WidgetDay(
                    date = day.date,
                    main = if (hebrew) day.hebrew else day.gregorian,
                    other = (if (hebrew) day.gregorian else day.hebrew).takeIf { both },
                    inMonth = day.inMonth,
                    holiday = day.isHoliday,
                    marks = day.marks.map { mark ->
                        when (mark) {
                            DayMark.EVENT, DayMark.HEBREW -> WidgetMark.EVENT
                            DayMark.DEVICE -> WidgetMark.DEVICE
                            DayMark.REMINDER -> WidgetMark.REMINDER
                        }
                    },
                    description = day.description(resources),
                )
            }
        },
    )
}

/** What a screen reader says of a day: both its dates, its holiday, and how many things it has. */
internal fun CalendarDay.description(resources: Resources): String = listOfNotNull(
    resources.getString(
        R.string.calendar_day_description,
        resources.getString(R.string.calendar_day, HebrewText.weekday(date), date.dayOfMonth, monthName(date)),
        hebrew,
    ),
    holiday,
    marks.size.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.calendar_marks, it, it) },
).joinToString(", ")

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
