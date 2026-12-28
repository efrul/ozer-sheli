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
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * `events.add`: a new event in the assistant's own calendar (ADR-0020), with no calendar app, account or permission.
 *
 * `title`, and `when`: a date and time, or a day alone (an `as_said` param) for an event of the whole day. The calendar
 * its date was said by is the one the event is kept and repeats by; for a day said otherwise ("מחר") that is the one
 * dates are chosen by in the settings. `repeat`: `yearly` (by the event's calendar), `monthly`, `weekly` or `daily`.
 * `month_end`, `hebrew_month_end` and `hebrew_monthly` with a `day` ([MonthDays]) need no `when`, and take `time`.
 * Or `days` (weekday numbers, Sunday = 1) with an optional `time`, for an event of every week ("כל יום שלישי בחמש"),
 * and with `repeat` `none` once on the next of each ("ביום שני ורביעי בשבע").
 * An event with an hour may end: at `until` (`HH:mm`, on the next day when it is not after the start) or after `length`
 * (seconds, less than a day). `before` (seconds) is how long before it to remind, in place of the usual alert. With
 * `last`, a date, `when` is the first of several days, up to [MOST_DAYS], or `day` is its number in the month of `last`
 * ("מ-3 עד 7 בפברואר"), the Hebrew one with `hebrew` ("מי״ז עד כ״א בתמוז"): the calendar keeps an event of one day, so
 * each day is one. They are whole days, with an alert on the first, or have the hours of `when` and `until`.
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
        val days = Args.weekdays(args, "days")
        val time = Args.string(args, "time")?.let(Values::parseTime)
        val monthly = Args.string(args, "repeat")?.uppercase()?.takeIf { MonthDays.text(it) != null }
        val drafts = if (days.isNotEmpty()) {
            onDays(title, days, time, context.now, settings, once = Args.string(args, "repeat") == "none")
                .map { it.copy(end = endOf(args, it)) }
        } else if (monthly != null) {
            val day = Args.int(args, "day")?.takeIf { it in 1..MonthDays.LAST_HEBREW_DAY } ?: 1
            val date = MonthDays.next(monthly, today, day)!!
            val hebrew = monthly != MonthDays.MONTH_END
            listOf(newEvent(date, settings, time).copy(title = title, hebrew = hebrew, repeat = monthly))
        } else {
            val last = Args.string(args, "last")
                ?.let { Values.parseDate(it) ?: Values.parseDateTime(it)?.toLocalDate() }
            val from = Args.string(args, "when") ?: last?.let { firstOf(args, it) }
            val said = once(args + ("when" to from), title, context, settings)
                ?: return BuiltinResult.fail("missing or bad date")
            val one = alertBefore(args, said)?.let { said.copy(alerts = listOf(it)) } ?: said
            if (last == null) listOf(one) else severalDays(one, last) ?: return BuiltinResult.fail("bad last day")
        }
        val first = drafts.minBy { it.date }
        val whenText = when {
            days.isNotEmpty() && first.repeat == EventRepeat.NONE.name ->
                hebrewJoin(drafts.map { it.date }.sorted().map { HebrewText.relativeDay(it, today) }) + hours(first)

            drafts.size > 1 && days.isEmpty() -> fromTo(first.date, drafts.last().date, today) + hours(first)

            else -> whenText(first, days, Args.string(args, "when")?.let(ParamValues::calendarOf), today)
        }
        val saved = if (context.dryRun) emptyList() else drafts.map { events.save(eventOf(it, null, zone())) }
        if (saved.isNotEmpty()) changed()
        return BuiltinResult(
            data = mapOf(
                "id" to (saved.firstOrNull()?.id ?: 0L),
                "title" to title,
                "date" to first.date.toString(),
                "time" to if (first.allDay) null else Values.hm(first.start),
                "until" to first.end?.takeIf { !first.allDay }?.let(Values::hm),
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
            .let { it.copy(end = endOf(args, it)) }
        // A date that not every year has gets the usual rule; the event's screen asks which one.
        return draft.copy(rule = ruleFor(draft))
    }

    /** The hour that the event of [draft] ends at, when one was said and it has an hour to start at. */
    private fun endOf(args: Map<String, Any?>, draft: EventDraft): LocalTime? {
        if (draft.allDay) return null
        val until = Args.string(args, "until")?.let(Values::parseTime)
        val length = Args.long(args, "length")?.takeIf { it in 1 until SECONDS_IN_DAY }
        return (until ?: length?.let { draft.start.plusSeconds(it) })?.takeIf { it != draft.start }
    }

    /**
     * How many minutes before the event `before` (seconds) is. One of the whole day has its alerts by the midnight that it
     * starts at, and "יום לפני" is nine in the morning of the day before.
     */
    private fun alertBefore(args: Map<String, Any?>, draft: EventDraft): Int? {
        val minutes = Args.long(args, "before")?.takeIf { it > 0 }?.let { (it / 60).toInt() } ?: return null
        return if (draft.allDay && minutes % MINUTES_IN_DAY == 0) minutes - NINE_IN_THE_MORNING else minutes
    }

    /** "מ-3 עד 7 בפברואר": `day` is of the month of [last], in the calendar that the last day was said by. */
    private fun firstOf(args: Map<String, Any?>, last: LocalDate): String? {
        val hebrew = Args.bool(args, "hebrew") == true ||
            Args.string(args, "last")?.let(ParamValues::calendarOf) == SaidCalendar.HEBREW
        val end = if (hebrew) HebrewYearly.of(last).first else last.dayOfMonth
        val day = Args.int(args, "day")?.takeIf { it in 1 until end } ?: return null
        return last.minusDays((end - day).toLong()).toString()
    }

    /**
     * [first], and the same for each day after it, to [last]; null when that is not two days to [MOST_DAYS]. "מיום חמישי עד
     * יום ראשון" is the Sunday after that Thursday.
     */
    private fun severalDays(first: EventDraft, last: LocalDate): List<EventDraft>? {
        val end = if (last <= first.date && last.plusDays(DAYS_IN_WEEK.toLong()) > first.date) {
            last.plusDays(DAYS_IN_WEEK.toLong())
        } else {
            last
        }
        val more = ChronoUnit.DAYS.between(first.date, end)
        if (more !in 1 until MOST_DAYS) return null
        val day = first.copy(repeat = EventRepeat.NONE.name, rule = null)
        return (0..more).map { n ->
            val alerts = if (n > 0 && day.allDay) emptyList() else day.alerts
            day.copy(date = first.date.plusDays(n), alerts = alerts)
        }
    }

    /**
     * One event of every week for each of [days], from its next day on; all seven are one event of every day. With
     * [once] each is only on its next day, which is not today when its hour has passed.
     */
    private fun onDays(
        title: String,
        days: Set<Int>,
        time: LocalTime?,
        now: LocalDateTime,
        settings: CalendarSettings,
        once: Boolean,
    ): List<EventDraft> {
        val today = now.toLocalDate()
        fun draft(date: LocalDate, repeat: EventRepeat) =
            newEvent(date, settings, time).copy(title = title, repeat = repeat.name)
        if (days.size == DAYS_IN_WEEK && !once) return listOf(draft(today, EventRepeat.DAILY))
        val number = ParamValues.weekdayNumber(today.dayOfWeek)
        val passed = once && time != null && time <= now.toLocalTime()
        return days.map { day ->
            val after = (day - number + DAYS_IN_WEEK) % DAYS_IN_WEEK
            val next = if (after == 0 && passed) DAYS_IN_WEEK else after
            draft(today.plusDays(next.toLong()), if (once) EventRepeat.NONE else EventRepeat.WEEKLY)
        }
    }

    internal companion object {
        /** The numbers of a `weekdays` param: Sunday = 1. */
        private const val DAYS_IN_WEEK = 7
        private const val SECONDS_IN_DAY = 24 * 3600L
        private const val MOST_DAYS = 31L
        private const val MINUTES_IN_DAY = 24 * 60
        private const val NINE_IN_THE_MORNING = 9 * 60

        /** "מיום ראשון, 3 בינואר עד יום חמישי, 7 בינואר". */
        fun fromTo(first: LocalDate, last: LocalDate, today: LocalDate): String {
            val from = HebrewText.relativeDay(first, today).removePrefix("ב")
            return "מ${if (from.first().isDigit()) "-" else ""}$from עד ${weekday(last)}, ${HebrewText.date(last)}"
        }

        /** " ב-10:00", ", מ-10:00 עד 11:00", and nothing for a whole day. */
        fun hours(draft: EventDraft): String {
            val end = draft.end
            return when {
                draft.allDay -> ""
                end == null -> " ב-${Values.hm(draft.start)}"
                else -> ", מ-${Values.hm(draft.start)} עד ${Values.hm(end)}"
            }
        }

        /** "מחר ב-10:00", "בי״ז בתמוז, יום חמישי", "כל שנה בי״ז בתמוז", "כל יום שלישי ב-17:00". */
        private fun whenText(draft: EventDraft, days: Set<Int>, said: SaidCalendar?, today: LocalDate): String {
            val time = hours(draft)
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

        private fun weekday(date: LocalDate): String =
            HebrewText.weekday(date).let { if (date.dayOfWeek == DayOfWeek.SATURDAY) it else "יום $it" }
    }
}
