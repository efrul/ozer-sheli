package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.builtins.HebrewDateParts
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
 * Or `days` (weekday numbers, Sunday = 1) with an optional `time`, for an event of every week ("כל יום שלישי בחמש"), or
 * once on each of them with `repeat: none` ("ביום שני ורביעי").
 *
 * With `when`, `time` is the hour on its day, and `also` is one more day that it is on ("מחר ומחרתיים"). `end` is the
 * hour that an event with an hour ends at: one that is not after the start is of the next day. An event is on one day
 * in the calendar, so one that goes on to `until` (a date) is on its first day, and its title says until when
 * ("חופשה עד יום חמישי"). With `until` and no `when`, the first day is the `day` of its month ("מ-5 עד 8 בינואר"),
 * the Hebrew one with `hebrew` ("מי״ז עד כ״א בתמוז").
 *
 * → `id`, `title`, `date`, `time` (none all day), `end`, `allDay`, `hebrew`, `when` ("מחר ב-10:00", "מחר מ-10:00 עד
 * 11:00") and `text`. The alert is the one new events get in the settings. Undo deletes the event. [changed] sets the
 * alerts anew.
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
        val days = Args.weekdays(args, "days")
        val end = Args.string(args, "end")?.let(Values::parseTime)
        val drafts = drafts(args, title, days, context, settings)
            .map { if (it.allDay) it else it.copy(end = end) }
            .sortedBy { it.date }
            .ifEmpty { return BuiltinResult.fail("missing or bad date") }
        val first = drafts.first()
        val whenText = whenText(drafts, days, calendarOf(args), today)
        val saved = if (context.dryRun) emptyList() else drafts.map { events.save(eventOf(it, null, zone())) }
        if (saved.isNotEmpty()) changed()
        return BuiltinResult(
            data = mapOf(
                "id" to (saved.firstOrNull()?.id ?: 0L),
                "title" to first.title,
                "date" to first.date.toString(),
                "time" to if (first.allDay) null else Values.hm(first.start),
                "end" to first.end?.let(Values::hm),
                "allDay" to first.allDay,
                "hebrew" to first.hebrew,
                "when" to whenText,
                "text" to "רשמתי ביומן, $whenText: ${first.title.trimEnd('.')}.",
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

    /** The events to write, or none when no day is said. */
    private fun drafts(
        args: Map<String, Any?>,
        title: String,
        days: Set<Int>,
        context: BuiltinContext,
        settings: CalendarSettings,
    ): List<EventDraft> {
        val today = context.now.toLocalDate()
        val time = Args.string(args, "time")?.let(Values::parseTime)
        val repeat = Args.string(args, "repeat")?.uppercase()
        val monthly = repeat?.takeIf { MonthDays.text(it) != null }
        return if (days.isNotEmpty()) {
            onDays(title, days, time, today, settings, weekly = repeat != EventRepeat.NONE.name)
        } else if (monthly != null) {
            val day = Args.int(args, "day")?.takeIf { it in 1..MonthDays.LAST_HEBREW_DAY } ?: 1
            val date = MonthDays.next(monthly, today, day)!!
            val hebrew = monthly != MonthDays.MONTH_END
            listOf(newEvent(date, settings, time).copy(title = title, hebrew = hebrew, repeat = monthly))
        } else {
            val event = once(args, title, time, context, settings) ?: return emptyList()
            val also = Args.string(args, "also")?.let(Values::parseDate)?.takeIf { it != event.date }
            listOfNotNull(event, also?.let { event.copy(date = it) })
        }
    }

    private fun once(
        args: Map<String, Any?>,
        title: String,
        time: LocalTime?,
        context: BuiltinContext,
        settings: CalendarSettings,
    ): EventDraft? {
        val until = Args.string(args, "until")?.let(Values::parseDate)
        val said = calendarOf(args)
        val raw = Args.string(args, "when")
            ?: firstDay(Args.int(args, "day") ?: return null, until ?: return null, said)?.toString()
            ?: return null
        val day = Values.parseDate(raw)
        val at = day?.atStartOfDay() ?: ParamValues.parseDateTime(raw, context.now) ?: return null
        val hebrew = when (said) {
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
        val name = title + until?.let { " עד " + untilText(it, at.toLocalDate(), said) }.orEmpty()
        val draft = newEvent(at.toLocalDate(), settings, time ?: at.toLocalTime().takeIf { day == null })
            .copy(title = name, hebrew = hebrew, repeat = repeat.name)
        // A date that not every year has gets the usual rule; the event's screen asks which one.
        return draft.copy(rule = ruleFor(draft))
    }

    /**
     * One event of every week for each of [days], from its next day on; all seven are one event of every day. When not
     * [weekly], an event once on each of them, the first of the week first: "ביום ראשון ושני", said on Monday, are the
     * next Sunday and the day after it.
     */
    private fun onDays(
        title: String,
        days: Set<Int>,
        time: LocalTime?,
        today: LocalDate,
        settings: CalendarSettings,
        weekly: Boolean,
    ): List<EventDraft> {
        fun draft(date: LocalDate, repeat: EventRepeat) =
            newEvent(date, settings, time).copy(title = title, repeat = repeat.name)
        if (weekly && days.size == DAYS_IN_WEEK) return listOf(draft(today, EventRepeat.DAILY))
        val now = ParamValues.weekdayNumber(today.dayOfWeek)
        fun next(day: Int) = today.plusDays(((day - now + DAYS_IN_WEEK) % DAYS_IN_WEEK).toLong())
        if (weekly) return days.map { draft(next(it), EventRepeat.WEEKLY) }
        val first = days.min()
        return days.map { draft(next(first).plusDays((it - first).toLong()), EventRepeat.NONE) }
    }

    /** The numbers of a `weekdays` param: Sunday = 1. */
    private companion object {
        const val DAYS_IN_WEEK = 7

        /** The calendar that the day was said by, or null for one said otherwise ("מחר"). */
        fun calendarOf(args: Map<String, Any?>): SaidCalendar? {
            Args.string(args, "when")?.let { return ParamValues.calendarOf(it) }
            if (Args.string(args, "until") == null) return null
            return if (Args.bool(args, "hebrew") == true) SaidCalendar.HEBREW else SaidCalendar.GREGORIAN
        }

        /** The [day] of the month of [until], or of the month before it ("מ-28 עד 3 בינואר"), in the calendar [said]. */
        fun firstDay(day: Int, until: LocalDate, said: SaidCalendar?): LocalDate? {
            fun dayOf(date: LocalDate) =
                if (said == SaidCalendar.HEBREW) HebrewDateParts.of(date).day else date.dayOfMonth
            val lastOfMonth = if (day <= dayOf(until)) until else until.minusDays(dayOf(until).toLong())
            return lastOfMonth.takeIf { day in 1..dayOf(it) }?.minusDays((dayOf(lastOfMonth) - day).toLong())
        }

        /**
         * Until when, as the title says it: "יום חמישי" in the week from [start], "8 בינואר" after it, "כ״א בתמוז" when
         * the first day was [said] by the Hebrew calendar.
         */
        fun untilText(until: LocalDate, start: LocalDate, said: SaidCalendar?): String = when {
            said == SaidCalendar.HEBREW -> HebrewDates(true).format(until, withYear = false)
            said == null && until < start.plusDays(DAYS_IN_WEEK.toLong()) -> weekday(until)
            else -> HebrewText.date(until)
        }

        /**
         * "מחר ב-10:00", "מחר מ-10:00 עד 11:00", "בי״ז בתמוז, יום חמישי", "כל שנה בי״ז בתמוז", "כל יום שלישי ב-17:00",
         * "ביום שני וביום רביעי".
         */
        fun whenText(drafts: List<EventDraft>, days: Set<Int>, said: SaidCalendar?, today: LocalDate): String {
            val draft = drafts.first()
            val start = Values.hm(draft.start)
            val time = when {
                draft.allDay -> ""
                draft.end != null -> " מ-$start עד ${Values.hm(draft.end)}"
                else -> " ב-$start"
            }
            val once = draft.repeat == EventRepeat.NONE.name
            if (once && drafts.size > 1) return hebrewJoin(drafts.map { HebrewText.relativeDay(it.date, today) }) + time
            if (days.isNotEmpty() && !once) return HebrewText.everyDays(days) + time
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
