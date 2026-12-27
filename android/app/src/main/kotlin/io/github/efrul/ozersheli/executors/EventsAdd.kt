package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.builtins.MonthDays
import io.github.efrul.ozersheli.data.model.EventRepeat
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.ui.calendar.EventDraft
import io.github.efrul.ozersheli.ui.calendar.eventOf
import io.github.efrul.ozersheli.ui.calendar.newEvent
import io.github.efrul.ozersheli.ui.calendar.ruleFor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * `events.add`: a new event in the assistant's own calendar (ADR-0020), with no calendar app, account or permission.
 *
 * `title`, and `when`: a date and time, or a day alone (an `as_said` param) for an event of the whole day. The calendar
 * its date was said by is the one the event is kept and repeats by; for a day said otherwise ("מחר") that is the one
 * dates are chosen by in the settings. `repeat`: `yearly` (by the event's calendar), `monthly`, `weekly` or `daily`.
 * `month_end`, `hebrew_month_end` and `hebrew_monthly` with a `day` ([MonthDays]) need no `when`, and take `time`.
 * Or `days` (weekday numbers, Sunday = 1) with an optional `time`, for an event of every week ("כל יום שלישי בחמש").
 *
 * → `id`, `title`, `date`, `time` (none all day), `allDay`, `hebrew`, `when` ("מחר ב-10:00") and `text`. The alert is
 * the one new events get in the settings. Undo deletes the event. [changed] sets the alerts anew.
 */
class EventsAdd(
    private val events: EventsRepository,
    private val settings: suspend () -> CalendarSettings,
    private val zone: () -> ZoneId,
    private val changed: suspend () -> Unit,
) : Builtin {
    override val id = "events.add"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val title = Args.string(args, "title") ?: return BuiltinResult.fail("missing title")
        val settings = settings()
        val today = context.now.toLocalDate()
        val days = weekdaysOf(args["days"])
        val time = Args.string(args, "time")?.let(Values::parseTime)
        val monthly = Args.string(args, "repeat")?.uppercase()?.takeIf { MonthDays.text(it) != null }
        val drafts = if (days.isNotEmpty()) {
            weekly(title, days, time, today, settings)
        } else if (monthly != null) {
            val day = Args.int(args, "day")?.takeIf { it in 1..MonthDays.LAST_HEBREW_DAY } ?: 1
            val date = MonthDays.next(monthly, today, day)!!
            val hebrew = monthly != MonthDays.MONTH_END
            listOf(newEvent(date, settings, time).copy(title = title, hebrew = hebrew, repeat = monthly))
        } else {
            listOf(once(args, title, context, settings) ?: return BuiltinResult.fail("missing or bad date"))
        }
        val first = drafts.minBy { it.date }
        val whenText = whenText(first, days, Args.string(args, "when")?.let(ParamValues::calendarOf), today)
        val saved = if (context.dryRun) emptyList() else drafts.map { events.save(eventOf(it, null, zone())) }
        if (saved.isNotEmpty()) changed()
        return BuiltinResult(
            data = mapOf(
                "id" to (saved.firstOrNull()?.id ?: 0L),
                "title" to title,
                "date" to first.date.toString(),
                "time" to if (first.allDay) null else Values.hm(first.start),
                "allDay" to first.allDay,
                "hebrew" to first.hebrew,
                "when" to whenText,
                "text" to "רשמתי ביומן, $whenText: ${title.trimEnd('.')}.",
            ),
            undo = if (saved.isEmpty()) {
                null
            } else {
                {
                    saved.forEach { events.delete(it.id) }
                    changed()
                }
            },
        )
    }

    private fun once(
        args: Map<String, Any?>,
        title: String,
        context: BuiltinContext,
        settings: CalendarSettings,
    ): EventDraft? {
        val raw = Args.string(args, "when") ?: return null
        val day = Values.parseDate(raw)
        val at = day?.atStartOfDay() ?: ParamValues.parseDateTime(raw, context.now) ?: return null
        val hebrew = when (ParamValues.calendarOf(raw)) {
            SaidCalendar.HEBREW -> true
            SaidCalendar.GREGORIAN -> false
            null -> settings.pickHebrew
        }
        val repeat = when (Args.string(args, "repeat")?.lowercase()) {
            "yearly" -> if (hebrew) EventRepeat.HEBREW_YEARLY else EventRepeat.YEARLY
            "monthly" -> EventRepeat.MONTHLY
            "weekly" -> EventRepeat.WEEKLY
            "daily" -> EventRepeat.DAILY
            else -> EventRepeat.NONE
        }
        val draft = newEvent(at.toLocalDate(), settings, at.toLocalTime().takeIf { day == null })
            .copy(title = title, hebrew = hebrew, repeat = repeat.name)
        // A date that not every year has gets the usual rule; the event's screen asks which one.
        return draft.copy(rule = ruleFor(draft))
    }

    /** One event of every week for each of [days], from its next day on; all seven are one event of every day. */
    private fun weekly(
        title: String,
        days: Set<Int>,
        time: LocalTime?,
        today: LocalDate,
        settings: CalendarSettings,
    ): List<EventDraft> {
        fun draft(date: LocalDate, repeat: EventRepeat) =
            newEvent(date, settings, time).copy(title = title, repeat = repeat.name)
        if (days.size == DAYS_IN_WEEK) return listOf(draft(today, EventRepeat.DAILY))
        val now = ParamValues.weekdayNumber(today.dayOfWeek)
        return days.map { day ->
            draft(today.plusDays(((day - now + DAYS_IN_WEEK) % DAYS_IN_WEEK).toLong()), EventRepeat.WEEKLY)
        }
    }

    /** The numbers of a `weekdays` param: Sunday = 1. */
    private fun weekdaysOf(value: Any?): Set<Int> = (value as? List<*>).orEmpty()
        .mapNotNull { it?.toString()?.toDoubleOrNull()?.toInt()?.takeIf { day -> day in 1..DAYS_IN_WEEK } }
        .toSortedSet()

    private companion object {
        const val DAYS_IN_WEEK = 7

        /** "מחר ב-10:00", "בי״ז בתמוז, יום חמישי", "כל שנה בי״ז בתמוז", "כל יום שלישי ב-17:00". */
        fun whenText(draft: EventDraft, days: Set<Int>, said: SaidCalendar?, today: LocalDate): String {
            val time = if (draft.allDay) "" else " ב-${Values.hm(draft.start)}"
            if (days.isNotEmpty()) return HebrewText.everyDays(days) + time
            val hebrew = "ב" + HebrewDates(true).format(draft.date, withYear = false)
            val day = when {
                draft.repeat == EventRepeat.HEBREW_YEARLY.name -> "כל שנה $hebrew"

                MonthDays.text(draft.repeat) != null ->
                    MonthDays.text(draft.repeat, HebrewYearly.of(draft.date).first)!!

                draft.repeat == EventRepeat.YEARLY.name -> "כל שנה ב-${HebrewText.date(draft.date)}"

                said == SaidCalendar.HEBREW -> "$hebrew, ${weekday(draft.date)}"

                else -> HebrewText.relativeDay(draft.date, today)
            }
            val again = when (draft.repeat) {
                EventRepeat.MONTHLY.name -> ", וכל חודש"
                EventRepeat.WEEKLY.name -> ", וכל שבוע"
                EventRepeat.DAILY.name -> ", וכל יום"
                else -> ""
            }
            return day + time + again
        }

        fun weekday(date: LocalDate): String =
            HebrewText.weekday(date).let { if (date.dayOfWeek == DayOfWeek.SATURDAY) it else "יום $it" }
    }
}
