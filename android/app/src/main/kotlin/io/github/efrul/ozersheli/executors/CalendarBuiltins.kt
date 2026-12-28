package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.MonthDays
import io.github.efrul.ozersheli.builtins.SaidName
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.events.DayPlan
import io.github.efrul.ozersheli.events.DayPlans
import io.github.efrul.ozersheli.events.events
import io.github.efrul.ozersheli.events.reminders
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import io.github.efrul.ozersheli.builtins.HebrewDates as KosherDates

/**
 * `calendar.events`: what there is on a day (docs/design/screens.md §18), the events of both calendars and the
 * reminders. `date` is the day (today by default); `range: week` is the seven days from it, `range: two_days` it and the
 * day after it, and `range: next` the first event after now. `next_week` is the seven days from the coming Sunday, and
 * `next_month` the calendar month after this one, whatever `date` is. A day that is past has only its events: a reminder that came is not one any more.
 * `range: free` says when the day is free ([FreeTime]), or at `time` if that is given.
 * `text` instead looks for what has that name ([SaidName]): the next one, or else the last one that was.
 *
 * → `count` (events), `reminders` (how many), `items` and `days` for the card ([planData]), `date`, `day` ("מחר"), and
 * `text`: a sentence with how many there are, then a line for each, all-day ones first ("מחר יש 2 אירועים ותזכורת
 * אחת.", "כל היום: יום הולדת לדנה.", "10:00 פגישה עם רונית · קפה ג'ו.", "12:00 תזכורת: לקחת תרופה."). `connect` is true
 * when there are no events and the phone's own calendars could be read too, if the user let ([canConnect]).
 */
class CalendarEvents(
    private val plans: DayPlans,
    private val names: suspend () -> DayNames,
    private val canConnect: suspend () -> Boolean = { false },
) : Builtin {
    override val id = "calendar.events"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CALENDAR)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val now = context.now
        val today = now.toLocalDate()
        Args.string(args, "text")?.let { said ->
            val plan = plans.find(today) { SaidName.isIn(said, it) }
            val at = plan?.date ?: today
            return result(listOfNotNull(plan), at, Agenda.dayLabel(at, today), Agenda.found(plan, said, today), now)
        }
        val raw = Args.string(args, "date")
        val day = if (raw == null) today else parseDate(raw, now) ?: return BuiltinResult.fail("bad date: $raw")
        return when (Args.string(args, "range")?.lowercase()) {
            NEXT -> {
                val plan = plans.next(now, today.plusDays(LOOK_AHEAD_DAYS))
                val at = plan?.date ?: today
                result(listOfNotNull(plan), at, Agenda.dayLabel(at, today), Agenda.next(plan, today), now)
            }

            WEEK -> {
                val week = plans.days(day, day.plusDays(DAYS_IN_WEEK))
                val label = if (day == today) COMING_WEEK else "בשבוע מ-" + HebrewDates.dayMonth(day)
                result(week, day, label, Agenda.days(week, label, now), now)
            }

            MONTH -> {
                val month = plans.days(day, day.plusMonths(1))
                val label = if (day == today) COMING_MONTH else "בחודש מ-" + HebrewDates.dayMonth(day)
                result(month, day, label, Agenda.days(month, label, now), now)
            }

            NEXT_WEEK -> {
                val from = today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
                val week = plans.days(from, from.plusDays(DAYS_IN_WEEK))
                result(week, from, "בשבוע הבא", Agenda.days(week, "בשבוע הבא", now), now)
            }

            NEXT_MONTH -> {
                val from = today.with(TemporalAdjusters.firstDayOfNextMonth())
                val month = plans.days(from, from.plusMonths(1))
                result(month, from, "בחודש הבא", Agenda.days(month, "בחודש הבא", now), now)
            }

            BIRTHDAYS -> {
                val next = plans.next(today, MOST_BIRTHDAYS, Agenda::isBirthday)
                val at = next.firstOrNull()?.date ?: today
                result(next, at, Agenda.dayLabel(at, today), Agenda.birthdays(next, today), now)
            }

            TWO_DAYS -> {
                val both = plans.days(day, day.plusDays(2))
                val label = Agenda.dayLabel(day, today) + " ו" + Agenda.dayLabel(day.plusDays(1), today)
                result(both, day, label, Agenda.days(both, label, now), now)
            }

            FREE -> {
                val plan = plans.day(day, withReminders = false)
                val at = Args.string(args, "time")?.let(Values::parseTime)
                free(listOf(plan), day, Agenda.dayLabel(day, today), FreeTime.text(plan, at, now), now)
            }

            FREE_WEEK -> {
                val week = List(DAYS_IN_WEEK.toInt()) { plans.day(day.plusDays(it.toLong()), withReminders = false) }
                val label = if (day == today) COMING_WEEK else "בשבוע מ-" + HebrewDates.dayMonth(day)
                free(week.filter { it.entries.isNotEmpty() }, day, label, FreeTime.week(week, label, now), now)
            }

            else -> {
                val plan = plans.day(day, withReminders = !day.isBefore(today))
                result(listOf(plan), day, Agenda.dayLabel(day, today), Agenda.day(plan, now), now)
            }
        }
    }

    /** When it is free: what the days have does not say it, so a card shows the words too. */
    private suspend fun free(days: List<DayPlan>, day: LocalDate, label: String, text: String, now: LocalDateTime) =
        result(days, day, label, text, now).let { it.copy(data = it.data + ("free" to true)) }

    private suspend fun result(
        days: List<DayPlan>,
        day: LocalDate,
        label: String,
        text: String,
        now: LocalDateTime,
    ): BuiltinResult = BuiltinResult(
        data = planData(days, now, names()) + mapOf(
            "count" to days.events,
            "reminders" to days.reminders,
            "date" to day.toString(),
            "day" to label,
            "connect" to (days.events == 0 && canConnect()),
            "text" to text,
        ),
    )

    private fun parseDate(text: String, now: LocalDateTime): LocalDate? =
        Values.parseDate(text) ?: Values.parseDateTime(text)?.toLocalDate() ?: ParamValues.parseDate(text, now)

    private companion object {
        const val NEXT = "next"
        const val WEEK = "week"
        const val MONTH = "month"
        const val NEXT_WEEK = "next_week"
        const val NEXT_MONTH = "next_month"
        const val TWO_DAYS = "two_days"
        const val BIRTHDAYS = "birthdays"
        const val FREE = "free"
        const val FREE_WEEK = "free_week"
        const val MOST_BIRTHDAYS = 5
        const val DAYS_IN_WEEK = 7L
        const val COMING_WEEK = "בשבוע הקרוב"
        const val COMING_MONTH = "בחודש הקרוב"

        /** How far "מה הפגישה הבאה שלי" looks. */
        const val LOOK_AHEAD_DAYS = 60L
    }
}

/** How a card names a day, by both calendars or the one that the calendar's setting shows ([shown]). */
class DayNames(private val dates: KosherDates, private val shown: CalendarDates) {
    /**
     * [day] as `label` ("היום", "מחר", else its weekday), `weekday`, `hebrew` ("ז׳ בטבת") and `civil` ("17 בדצמבר"),
     * `holiday`, and its leaf of the calendar: `number` and `month` ("ז׳", "טבת").
     */
    fun of(day: LocalDate, today: LocalDate): Map<String, Any?> = mapOf(
        "date" to day.toString(),
        "label" to when (day) {
            today -> "היום"
            today.plusDays(1) -> "מחר"
            today.minusDays(1) -> "אתמול"
            else -> HebrewDates.weekday(day)
        },
        "weekday" to HebrewDates.weekday(day),
        "hebrew" to dates.format(day, withYear = false).takeIf { shown.hasHebrew },
        "civil" to HebrewDates.dayMonth(day).takeIf { shown.hasGregorian },
        "holiday" to dates.holiday(day),
        "number" to if (shown.hasHebrew) dates.number(HebrewDateParts.of(day).day) else day.dayOfMonth.toString(),
        "month" to if (shown.hasHebrew) dates.month(day) else HebrewDates.month(day),
    )
}

/**
 * What the card shows of [days] ([io.github.efrul.ozersheli.assist.AgendaAnswer]): `items` in their order (`kind` event,
 * phone or reminder, `id`, `title`, `time`, `end`, `allDay`, `location`, `repeat`, `date`, `day`), and how each day is
 * headed, `days` ([DayNames]). Of today's items `state` says which is `over`, which is on (`now`) and which comes `next`,
 * and which reminder's hour passed (`late`), and `away` in how long the next one comes ("בעוד 40 דקות").
 */
internal fun planData(days: List<DayPlan>, now: LocalDateTime, names: DayNames): Map<String, Any?> {
    val today = now.toLocalDate()
    val time = now.toLocalTime()
    val next = days.firstOrNull { it.date == today }?.entries?.firstOrNull { it.time?.isAfter(time) == true }
    fun state(entry: DayEntry, day: LocalDate) = when {
        entry === next -> "next"
        entry.isOver(day, now) -> "over"
        entry.isOn(day, now) -> "now"
        entry.source == EntrySource.REMINDER && day.atTime(entry.time ?: time).isBefore(now) -> "late"
        else -> null
    }
    return mapOf(
        "items" to days.flatMap { plan ->
            plan.entries.map { entry ->
                entry.toData(plan.date, today) + mapOf(
                    "state" to state(entry, plan.date),
                    "away" to entry.time?.takeIf { entry === next }?.let { away(time, it) },
                )
            }
        },
        "days" to days.map { names.of(it.date, today) },
    )
}

/** "בעוד 40 דקות", rounded up to a whole minute; null when it is further than the next few hours. */
private fun away(from: LocalTime, to: LocalTime): String? {
    val minutes = (Duration.between(from, to).seconds + SECONDS_IN_MINUTE - 1) / SECONDS_IN_MINUTE
    return if (minutes in 1..SOON_MINUTES) "בעוד " + HebrewText.duration(minutes * SECONDS_IN_MINUTE) else null
}

private const val SECONDS_IN_MINUTE = 60L
private const val SOON_MINUTES = 180L

private fun DayEntry.toData(day: LocalDate, today: LocalDate): Map<String, Any?> = mapOf(
    "kind" to when (source) {
        EntrySource.OURS -> "event"
        EntrySource.DEVICE -> "phone"
        EntrySource.REMINDER -> "reminder"
    },
    "id" to id,
    "title" to title.ifEmpty { Agenda.UNTITLED },
    "time" to time?.let(HebrewDates::time),
    "end" to until?.let(HebrewDates::time),
    "allDay" to (time == null && until == null),
    "location" to place,
    "repeat" to repeat?.lowercase(),
    "date" to day.toString(),
    "day" to Agenda.dayLabel(day, today),
    "goesOn" to goesOn,
    "endsLater" to endsLater,
    "epochMillis" to beginMillis,
    "endMillis" to endMillis,
)

/** The words of a plan, as the assistant says them. */
internal object Agenda {
    /** What comes after these is counted, not listed: speech of more is too long to follow. */
    const val MAX_LISTED = 8

    const val UNTITLED = "אירוע בלי כותרת"

    /**
     * "היום", "מחר", "מחרתיים", "אתמול", "ביום שלישי" (within a week either way: the calendar looks ahead, the call log
     * back), or "ב-22 בדצמבר".
     */
    fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
        today -> "היום"
        today.plusDays(1) -> "מחר"
        today.plusDays(2) -> "מחרתיים"
        today.minusDays(1) -> "אתמול"
        in today.plusDays(3)..today.plusDays(6) -> "ב" + HebrewDates.weekday(day)
        in today.minusDays(6)..today.minusDays(2) -> "ב" + HebrewDates.weekday(day)
        else -> "ב-" + HebrewDates.dayMonth(day)
    }

    /** One day. What is already over today is not told: "היום יש עוד אירוע אחד ותזכורת אחת." and their lines. */
    fun day(plan: DayPlan, now: LocalDateTime): String {
        val today = now.toLocalDate()
        val label = dayLabel(plan.date, today)
        val left = if (plan.date == today) plan.entries.filterNot { it.isOver(today, now) } else plan.entries
        val head = when {
            plan.date.isBefore(today) -> when (left.size) {
                0 -> "$label לא היו אירועים ביומן."
                1 -> "$label היה ביומן אירוע אחד."
                else -> "$label היו ביומן ${countsOf(left)}."
            }

            plan.entries.isEmpty() -> nothing(label)

            left.isEmpty() -> "להיום לא נשאר כלום."

            left.size < plan.entries.size -> "$label יש עוד ${countsOf(left)}."

            else -> has(label, left)
        }
        return (listOf(head) + listed(left.map { line(it) })).joinToString("\n")
    }

    /** Several days: how much there is in all, and each line begins with its day. */
    fun days(plans: List<DayPlan>, label: String, now: LocalDateTime): String {
        val today = now.toLocalDate()
        val left = plans.flatMap { plan ->
            plan.entries.filterNot { it.isOver(plan.date, now) }.map { plan.date to it }
        }
        if (left.isEmpty()) return nothing(label)
        val told = left.map { (day, entry) -> line(entry, dayLabel(day, today)) }
        return (listOf(has(label, left.map { (_, entry) -> entry })) + listed(told)).joinToString("\n")
    }

    /** "האירוע הבא: מחר ב-10:00, פגישה עם רונית · קפה ג'ו." */
    fun next(plan: DayPlan?, today: LocalDate): String {
        val entry = plan?.entries?.firstOrNull() ?: return "אין אירועים ביומן בחודשיים הקרובים."
        val at = entry.time?.let { " ב-" + HebrewDates.time(it) }.orEmpty()
        return "האירוע הבא: ${dayLabel(plan.date, today)}$at, ${what(entry)}."
    }

    /** "חתונה של דנה: ב-19 בינואר ב-19:00, בעוד 23 ימים." */
    fun found(plan: DayPlan?, said: String, today: LocalDate): String {
        val entry = plan?.entries?.firstOrNull() ?: return "לא מצאתי ביומן \"$said\"."
        return whenIs(entry, plan.date, today)
    }

    /** Whether [title] is somebody's birthday, as people and the calendars of Google write it. */
    fun isBirthday(title: String): Boolean = BIRTHDAY.containsMatchIn(title)

    /** Each of the next birthdays on its line, the soonest first. */
    fun birthdays(plans: List<DayPlan>, today: LocalDate): String {
        val lines = plans.flatMap { plan -> plan.entries.map { whenIs(it, plan.date, today) } }
        return when (lines.size) {
            0 -> "אין ימי הולדת ביומן בשנה הקרובה."
            1 -> lines.single()
            else -> (listOf("ימי ההולדת הקרובים:") + lines).joinToString("\n")
        }
    }

    private val BIRTHDAY = Regex("""יום ה?הולדת|יו?מולדת|ימי הולדת|\bbirthday\b""", RegexOption.IGNORE_CASE)

    private fun whenIs(entry: DayEntry, date: LocalDate, today: LocalDate): String {
        val at = entry.time?.let { " ב-" + HebrewDates.time(it) }.orEmpty()
        val days = ChronoUnit.DAYS.between(today, date)
        val away = when {
            days > 2 -> ", בעוד $days ימים"
            days < -1 -> ", לפני " + if (days == -2L) "יומיים" else "${-days} ימים"
            else -> ""
        }
        return "${what(entry)}: ${dayLabel(date, today)}$at$away."
    }

    private fun has(label: String, entries: List<DayEntry>): String {
        val where = if (entries.none { it.source == EntrySource.REMINDER }) " ביומן" else ""
        return "$label יש$where ${countsOf(entries)}."
    }

    private fun nothing(label: String): String = "$label אין אירועים ואין תזכורות."

    /** "3 אירועים ו-2 תזכורות", "אירוע אחד ותזכורת אחת", "תזכורת אחת". */
    private fun countsOf(entries: List<DayEntry>): String {
        val reminders = entries.count { it.source == EntrySource.REMINDER }
        val events = entries.size - reminders
        return listOfNotNull(
            count(events, "אירוע אחד", "אירועים"),
            count(reminders, "תזכורת אחת", "תזכורות")?.let { if (events > 0) hebrewPrefix("ו", it) else it },
        ).joinToString(" ")
    }

    private fun count(n: Int, one: String, many: String): String? = when (n) {
        0 -> null
        1 -> one
        else -> "$n $many"
    }

    private fun listed(lines: List<String>): List<String> {
        val more = lines.size - MAX_LISTED
        return when {
            more <= 0 -> lines
            more == 1 -> lines.take(MAX_LISTED) + "ועוד אחד."
            else -> lines.take(MAX_LISTED) + "ועוד $more."
        }
    }

    /**
     * "כל היום: יום הולדת לדנה.", "10:00 פגישה עם רונית · קפה ג'ו.", "12:00 תזכורת: לקחת תרופה.", or "עד 09:00 משמרת."
     * for one from the day before. With a [day] it begins with it, and says of a reminder that comes on others too that
     * it does: "מחר 08:00 תזכורת: לקחת תרופה, כל יום."
     */
    fun line(entry: DayEntry, day: String? = null): String {
        val time = entry.time
        val end = entry.until
        val at = when {
            time != null -> HebrewDates.time(time)
            entry.goesOn && end != null -> "עד " + HebrewDates.time(end)
            else -> "כל היום:"
        }
        val repeat = if (day == null) null else repeatOf(entry)
        return listOfNotNull(day, at, what(entry)).joinToString(" ") + repeat?.let { ", $it" }.orEmpty() + "."
    }

    private fun repeatOf(entry: DayEntry): String? = when (
        entry.repeat.takeIf {
            entry.source == EntrySource.REMINDER
        }
    ) {
        ReminderRepeat.DAILY.name -> "כל יום"
        ReminderRepeat.WEEKDAYS.name -> "כל יום חול"
        ReminderRepeat.WEEKLY.name -> "כל שבוע"
        ReminderRepeat.MONTHLY.name -> "כל חודש"
        else -> entry.repeat?.let { MonthDays.text(it) }
    }

    private fun what(entry: DayEntry): String {
        val title = entry.title.trim().trimEnd('.', '!', '?').ifEmpty { UNTITLED }
        val where = entry.place?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
        return (if (entry.source == EntrySource.REMINDER) "תזכורת: " else "") + title + where
    }
}
