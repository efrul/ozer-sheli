package io.github.efrul.ozersheli.events

import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.ui.calendar.CalendarModel
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import io.github.efrul.ozersheli.ui.calendar.dayStart
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** What there is on one day, all-day things first and then by the hour. */
data class DayPlan(val date: LocalDate, val entries: List<DayEntry>)

/**
 * What there is on a day or on several (docs/design/screens.md §18): the events of both calendars ([calendar]) and the
 * reminders, for "מה יש לי היום" and "מה התזכורות שלי".
 */
class DayPlans(
    private val calendar: CalendarSource,
    private val reminders: RemindersRepository,
    private val zone: () -> ZoneId,
) {
    /**
     * [day] as a whole, with the reminders of every day and every week that come on it. Without [withEvents] only the
     * reminders, and without [withReminders] only the events.
     */
    suspend fun day(day: LocalDate, withEvents: Boolean = true, withReminders: Boolean = true): DayPlan {
        val zone = zone()
        val events = if (withEvents) events(day) else emptyList()
        val due = if (withReminders) {
            reminders.occurrences(dayStart(day, zone), dayStart(day.plusDays(1), zone))
                .map { (at, reminder) -> CalendarModel.entry(reminder, at, zone) }
        } else {
            emptyList()
        }
        return DayPlan(day, CalendarModel.sorted(events + due))
    }

    /**
     * The days from [from] until (not including) [until] that have something. A reminder that repeats is there once, at
     * its next time, and not on each of the days.
     */
    suspend fun days(from: LocalDate, until: LocalDate, withEvents: Boolean = true): List<DayPlan> {
        val busy = if (withEvents) calendar.daysWithEvents(from, until) else emptySet()
        val due = due(from, until)
        return (busy + due.keys).sorted().map { day ->
            val events = if (day in busy) events(day) else emptyList()
            DayPlan(day, CalendarModel.sorted(events + due[day].orEmpty()))
        }
    }

    /** All the reminders that wait, each at its next time. */
    suspend fun reminders(): List<DayPlan> =
        due(null, null).toSortedMap().map { (day, entries) -> DayPlan(day, CalendarModel.sorted(entries)) }

    /**
     * The next event after [now], on its day, or null when there is none until [until]. On a day that has both, one with
     * an hour comes before one of the whole day: "הפגישה הבאה" is the meeting, not the birthday.
     */
    suspend fun next(now: LocalDateTime, until: LocalDate): DayPlan? {
        val today = now.toLocalDate()
        return calendar.daysWithEvents(today, until).sorted().firstNotNullOfOrNull { day ->
            val ahead = events(day).filter { entry ->
                val at = entry.time
                if (at == null) day.isAfter(today) && !entry.goesOn else day.atTime(at).isAfter(now)
            }
            (ahead.firstOrNull { it.time != null } ?: ahead.firstOrNull())?.let { DayPlan(day, listOf(it)) }
        }
    }

    /**
     * The things whose title is [wanted], on the first day from [today] on that has one, or else on the last one before
     * it; null when there are none within [LOOK_FOR_DAYS]. A reminder that came is not looked for.
     */
    suspend fun find(today: LocalDate, wanted: (String) -> Boolean): DayPlan? {
        val until = today.plusDays(LOOK_FOR_DAYS)
        val due = due(today, until).mapValues { (_, all) ->
            all.filter { wanted(it.title) }
        }.filterValues { it.isNotEmpty() }
        val day = (calendar.daysWith(today, until, wanted) + due.keys).minOrNull()
            ?: calendar.daysWith(today.minusDays(LOOK_FOR_DAYS), today, wanted).maxOrNull()
            ?: return null
        return DayPlan(day, CalendarModel.sorted(events(day).filter { wanted(it.title) } + due[day].orEmpty()))
    }

    /** The next [most] things whose title is [wanted], each on its next day from [today] on, within [LOOK_FOR_DAYS]. */
    suspend fun next(today: LocalDate, most: Int, wanted: (String) -> Boolean): List<DayPlan> {
        val until = today.plusDays(LOOK_FOR_DAYS)
        val due = due(today, until)
        val told = mutableSetOf<String>()
        return (calendar.daysWith(today, until, wanted) + due.keys).sorted().map { day ->
            val all = events(day) + due[day].orEmpty()
            // What comes every year may come twice within the days that are looked at.
            DayPlan(day, all.filter { wanted(it.title) && told.size < most && told.add(it.title.trim()) })
        }.filter { it.entries.isNotEmpty() }
    }

    private suspend fun events(day: LocalDate): List<DayEntry> =
        calendar.events(day).map { CalendarModel.entry(it, day) }

    private suspend fun due(from: LocalDate?, until: LocalDate?): Map<LocalDate, List<DayEntry>> {
        val zone = zone()
        return reminders.pendingNow()
            .map { Instant.ofEpochMilli(it.triggerAt) to it }
            .groupBy(
                keySelector = { (at, _) -> at.atZone(zone).toLocalDate() },
                valueTransform = { (at, reminder) -> CalendarModel.entry(reminder, at, zone) },
            )
            .filterKeys { (from == null || it >= from) && (until == null || it < until) }
    }

    private companion object {
        /** A year and a leap month: what comes once a year is there. */
        const val LOOK_FOR_DAYS = 400L
    }
}

/** How many events there are in a plan, and how many reminders. */
internal val List<DayPlan>.events: Int
    get() = sumOf { day -> day.entries.count { it.source != EntrySource.REMINDER } }

internal val List<DayPlan>.reminders: Int
    get() = sumOf { day -> day.entries.count { it.source == EntrySource.REMINDER } }
