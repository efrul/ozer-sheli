package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.builtins.MonthDays
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.events.DayPlans
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.Unattended
import io.github.efrul.ozersheli.reminders.ReminderScheduler
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.coroutines.currentCoroutineContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Arms and cancels alarms; an interface so reminder builtins can be tested without AlarmManager. */
interface ReminderAlarms {
    fun schedule(reminder: Reminder)

    fun cancel(id: Long)

    /** Closes the alert of a reminder that rang. */
    fun close(id: Long) = Unit

    /** The reminder whose alert came last, of those that are still on the phone, and when it came. */
    fun shown(): Pair<Long, Instant>? = null
}

class SchedulerAlarms(private val scheduler: ReminderScheduler) : ReminderAlarms {
    override fun schedule(reminder: Reminder) = scheduler.schedule(reminder)

    override fun cancel(id: Long) = scheduler.cancel(id)

    override fun close(id: Long) = scheduler.close(id)

    override fun shown(): Pair<Long, Instant>? = scheduler.shown()
}

private fun Reminder.toData(zone: ZoneId): Map<String, Any?> {
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(triggerAt), zone)
    return mapOf(
        "id" to id,
        "text" to text,
        "epochMillis" to triggerAt,
        "time" to HebrewDates.time(at.toLocalTime()),
        "date" to at.toLocalDate().toString(),
        "repeat" to repeat.name.lowercase(),
    )
}

/** How often a reminder that repeats comes: "כל יום", "כל יום שלישי". */
private fun Reminder.everyLabel(zone: ZoneId): String = when (repeat) {
    ReminderRepeat.NONE -> ""
    ReminderRepeat.DAILY -> "כל יום"
    ReminderRepeat.WEEKDAYS -> "כל יום חול"
    ReminderRepeat.WEEKLY -> "כל ${HebrewDates.weekday(at(zone).toLocalDate())}"
    ReminderRepeat.HEBREW_YEARLY -> "כל שנה"
    else -> "כל חודש"
}

private fun repeatOf(value: String?): ReminderRepeat? = when (value?.trim()?.lowercase()) {
    null, "", "none", "once" -> ReminderRepeat.NONE
    "daily", "day", "every_day" -> ReminderRepeat.DAILY
    "weekdays", "workdays" -> ReminderRepeat.WEEKDAYS
    "weekly", "week" -> ReminderRepeat.WEEKLY
    "monthly", "month" -> ReminderRepeat.MONTHLY
    "month_end" -> ReminderRepeat.MONTH_END
    "hebrew_monthly" -> ReminderRepeat.HEBREW_MONTHLY
    "hebrew_month_end" -> ReminderRepeat.HEBREW_MONTH_END
    "hebrew_yearly", "hebrew-yearly" -> ReminderRepeat.HEBREW_YEARLY
    else -> null
}

/**
 * `reminders.create`: `text`, `when` (ISO-8601 date-time, `HH:mm`, or epoch millis), and how it repeats: `repeat`
 * (`none`, `daily`, `weekdays`, `weekly`, `monthly`, `month_end`, `hebrew_monthly`, `hebrew_month_end`,
 * `hebrew_yearly`) or `days` (weekday numbers 1–7, Sunday = 1, as a
 * `weekdays` param holds them). `day` (1–31) moves the first reminder to that day of the month, at the time of `when`
 * ([onDayOfMonth]): with `repeat: monthly`, "ב-10 בכל חודש". `date` (ISO-8601) moves it to that date, at the time of
 * `when`: with `repeat: hebrew_yearly`, "כל שנה בכ״ו בטבת", and the reminder repeats on that date's Hebrew day and
 * month. `month_end` and `hebrew_month_end` are the last day of every month, and `hebrew_monthly` is `day` of every
 * Hebrew month, its 1st without one ([MonthDays]), at the time of `when`; the result then has `every`, which says so ("ביום האחרון של כל
 * חודש"). `style` is how it comes (`quiet`, `sound`, `ring`, `full`), instead of the way of the settings. → `id`, `text`,
 * `epochMillis`, `time`, `date` of the first reminder ([reminderSchedule]). Fails for a time more than a minute in the
 * past, or a bad `day`. Undo deletes the reminders and their alarms.
 */
class RemindersCreate(
    private val reminders: RemindersRepository,
    private val alarms: ReminderAlarms,
    private val zone: () -> ZoneId,
) : Builtin {
    override val id = "reminders.create"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        val zone = zone()
        var at = Args.instant(args, "when", context.now, zone) ?: return BuiltinResult.fail("missing or bad time")
        val day = if (args["day"] != null) {
            Args.int(args, "day")?.takeIf { it in 1..31 } ?: return BuiltinResult.fail("bad day")
        } else {
            null
        }
        val hebrewDay = day?.coerceAtMost(MonthDays.LAST_HEBREW_DAY) ?: 1
        val monthly = repeatOf(Args.string(args, "repeat"))?.name?.takeIf { MonthDays.text(it) != null }
        if (monthly != null) {
            val time = LocalDateTime.ofInstant(at, zone).toLocalTime()
            val today = context.now.toLocalDate()
            // Today's, when the hour is still ahead, and otherwise the next one.
            val from = if (today.atTime(time).isBefore(context.now)) today.plusDays(1) else today
            at = MonthDays.next(monthly, from, hebrewDay)!!.atTime(time).atZone(zone).toInstant()
        } else if (day != null) {
            val time = LocalDateTime.ofInstant(at, zone).toLocalTime()
            at = onDayOfMonth(day, time, context.now).atZone(zone).toInstant()
        }
        if (args["date"] != null) {
            val date = Args.string(args, "date")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
                ?: return BuiltinResult.fail("bad date")
            at = date.atTime(LocalDateTime.ofInstant(at, zone).toLocalTime()).atZone(zone).toInstant()
        }
        val now = context.now.atZone(zone).toInstant()
        if (at.isBefore(now.minusSeconds(60))) return BuiltinResult.fail("time is in the past")
        val schedule = reminderSchedule(args, LocalDateTime.ofInstant(at, zone))
            ?: return BuiltinResult.fail("bad repeat or days")
        val style = Args.string(args, "style")?.let { said ->
            AlertStyle.entries.firstOrNull { it.name.equals(said, ignoreCase = true) }
                ?: return BuiltinResult.fail("bad style")
        }
        val every = mapOf("every" to monthly?.let { MonthDays.text(it, hebrewDay) })
        if (context.dryRun) {
            val (first, repeat) = schedule.first()
            val preview = Reminder(text = text, triggerAt = first.millis(zone), repeat = repeat, createdAt = 0)
            return BuiltinResult(data = preview.toData(zone) + every)
        }
        // "כל שעה תזכיר לי לשתות מים": the one of this hour comes instead of the one before, which was not marked done.
        if (currentCoroutineContext()[Unattended] != null && schedule.all { it.second == ReminderRepeat.NONE }) {
            reminders.pendingNow()
                .filter { it.text == text && it.repeat == ReminderRepeat.NONE && it.triggerAt < now.toEpochMilli() }
                .forEach {
                    alarms.cancel(it.id)
                    // It rang: its notification would stay, with buttons of a reminder that is gone.
                    alarms.close(it.id)
                    reminders.delete(it.id)
                }
        }
        val created = schedule.map { (first, repeat) ->
            reminders.create(
                text,
                Instant.ofEpochMilli(first.millis(zone)),
                repeat,
                dayOfMonth = if (monthly == MonthDays.HEBREW_MONTHLY) hebrewDay else day,
                alertStyle = style,
            ).also { alarms.schedule(it) }
        }
        return BuiltinResult(
            data = created.first().toData(zone) + every,
            undo = {
                for (reminder in created) {
                    alarms.cancel(reminder.id)
                    reminders.delete(reminder.id)
                }
            },
        )
    }
}

/**
 * The reminders that [args] ask for, from [at] (the first time asked): when each first rings and how it repeats,
 * soonest first; null when `repeat` or `days` does not read. With `days`, all seven repeat daily, Sunday to Thursday
 * repeat on weekdays (the Israeli work week), and any other set makes one weekly reminder per day. Each starts on its
 * first day at or after [at].
 */
internal fun reminderSchedule(args: Map<String, Any?>, at: LocalDateTime): List<Pair<LocalDateTime, ReminderRepeat>>? {
    val days = weekdays(args["days"]) ?: return null
    if (days.isEmpty()) {
        val repeat = repeatOf(Args.string(args, "repeat")) ?: return null
        val first = if (repeat == ReminderRepeat.WEEKDAYS) nextOn(at, WORK_WEEK) else at
        return listOf(first to repeat)
    }
    return when {
        days.size == 7 -> listOf(at to ReminderRepeat.DAILY)
        days == WORK_WEEK -> listOf(nextOn(at, WORK_WEEK) to ReminderRepeat.WEEKDAYS)
        else -> days.map { nextOn(at, setOf(it)) to ReminderRepeat.WEEKLY }.sortedBy { it.first }
    }
}

/**
 * The first [time] on day [day] of a month, from [now]: this month's when it is still ahead, otherwise next month's.
 * A month too short for [day] gets its last day ("ב-31" in February is the 28th or 29th).
 */
internal fun onDayOfMonth(day: Int, time: LocalTime, now: LocalDateTime): LocalDateTime {
    var month = YearMonth.from(now)
    while (true) {
        val at = month.atDay(minOf(day, month.lengthOfMonth())).atTime(time)
        if (!at.isBefore(now)) return at
        month = month.plusMonths(1)
    }
}

private val WORK_WEEK = setOf(
    DayOfWeek.SUNDAY,
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
)

/** Weekday numbers 1–7 (Sunday = 1), as a list or a comma-separated text: empty for none, null when one is bad. */
private fun weekdays(value: Any?): Set<DayOfWeek>? {
    val items = when (value) {
        null -> return emptySet()
        is Collection<*> -> value.toList()
        else -> value.toString().split(',', ' ').filter { it.isNotBlank() }
    }
    return items.map { item ->
        val number = (item as? Number)?.toInt() ?: item.toString().trim().toIntOrNull() ?: return null
        if (number !in 1..7) return null
        ParamValues.weekdayOf(number)
    }.toSet()
}

private fun nextOn(at: LocalDateTime, days: Set<DayOfWeek>): LocalDateTime {
    var day = at
    while (day.dayOfWeek !in days) day = day.plusDays(1)
    return day
}

private fun LocalDateTime.millis(zone: ZoneId): Long = atZone(zone).toInstant().toEpochMilli()

/**
 * `reminders.list`: the reminders of `range`: `today`, `tomorrow`, `two_days` (both), `week` (the default: today and the
 * seven days after it) or `all`. → `count`, `items` and `days` for the card ([planData]; an item has its words in `text` too), and
 * `summary`, the first of them in one sentence, only when there are any.
 */
class RemindersList(private val plans: DayPlans, private val names: suspend () -> DayNames) : Builtin {
    override val id = "reminders.list"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val today = context.now.toLocalDate()
        val days = when (Args.string(args, "range")?.lowercase()) {
            "today" -> listOf(plans.day(today, withEvents = false))
            "tomorrow" -> listOf(plans.day(today.plusDays(1), withEvents = false))
            "two_days" -> plans.days(today, today.plusDays(1), withEvents = false)
            "all" -> plans.reminders()
            else -> plans.days(today, today.plusDays(DAYS_AHEAD), withEvents = false)
        }
        val shown = planData(days, context.now, names())
        val items = (shown["items"] as List<*>).filterIsInstance<Map<*, *>>()
        val data = shown + mapOf(
            "count" to items.size,
            "items" to items.map { it + ("text" to it["title"]) },
            "only" to "reminders",
        )
        val told = days.flatMap { plan -> plan.entries.map { plan.date to it } }.take(MAX_TOLD).map { (day, entry) ->
            val word = when (day) {
                today -> "היום"
                today.plusDays(1) -> "מחר"
                else -> HebrewDates.weekday(day)
            }
            "$word ${entry.time?.let(HebrewDates::time).orEmpty()} ${entry.title}"
        }
        return BuiltinResult(
            data = when (items.size) {
                0 -> data
                1 -> data + ("summary" to "יש תזכורת אחת: ${told.first()}")
                else -> data + ("summary" to "יש ${items.size} תזכורות: ${told.joinToString(", ")}")
            },
        )
    }

    private companion object {
        /** Today and the seven days after it. */
        const val DAYS_AHEAD = 8L
        const val MAX_TOLD = 5
    }
}

/**
 * Finds a pending reminder by `id`, or by words of its `text`, its hour in `at` and its `day`; without them, the next one
 * due. Only [among] those that are asked about.
 */
internal suspend fun RemindersRepository.findPending(
    args: Map<String, Any?>,
    zone: ZoneId,
    among: (Reminder) -> Boolean = { true },
): Reminder? {
    Args.long(args, "id")?.let { id -> return get(id)?.takeIf { !it.done } }
    val at = Args.string(args, "at")?.let { ParamValues.parseTime(it) }
    val day = Args.string(args, "day")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
    val all = pendingNow().filter(among).map { it to LocalDateTime.ofInstant(Instant.ofEpochMilli(it.triggerAt), zone) }
        .filter { (_, rings) -> day == null || rings.toLocalDate() == day }
    fun ringing(hour: LocalTime) = all.filter { (_, rings) -> rings.toLocalTime() == hour }
    // "של שמונה" is 08:00, and when there is none then, 20:00. Said as an hour of the evening it is no other one.
    val pending = when {
        at == null -> all
        at.hour >= EVENING -> ringing(at)
        else -> ringing(at).ifEmpty { ringing(at.plusHours(HALF_DAY)) }
    }
    val found = pending.map { it.first }
    val text = Args.string(args, "text")?.takeUnless { it.trim() in NEXT } ?: return found.firstOrNull()
    val key = HebrewText.normalize(text)
    return found.firstOrNull { HebrewText.normalize(it.text) == key }
        ?: found.firstOrNull {
            HebrewText.normalize(it.text).contains(key) ||
                key.contains(HebrewText.normalize(it.text))
        }
        ?: found.firstOrNull { it.isAbout(HebrewText.contentWords(key)) }
}

/** "לכביסה" and "הכביסה" are about "להוציא כביסה": every one of [words] is in the reminder, with or without a "ל". */
private fun Reminder.isAbout(words: List<String>): Boolean {
    val own = HebrewText.contentWords(text)
    return words.isNotEmpty() && words.all { word ->
        own.any { HebrewText.saysWord(it, word) || (it.length >= WHOLE_WORD && HebrewText.saysWord(word, it)) }
    }
}

/** A shorter word begins too many others. */
private const val WHOLE_WORD = 3

/** What says that the next one is meant, as an answer to "איזו תזכורת לבטל?". */
private val NEXT = setOf("הקרובה", "הבאה", "הראשונה", "את הקרובה", "את הבאה", "את הראשונה")

private const val HALF_DAY = 12L
private const val EVENING = 19

/**
 * `reminders.complete`: `id`, or `text`, the hour `at` (`HH:mm`) and the `day` → `id`, `text`. A repeating reminder moves to
 * its next time. Undo puts the reminder back as it was.
 *
 * With `cancel` (true) it is not to come: one that repeats ends, when it is found by its `text`, by `at` or by `every`
 * (only one that repeats), and by its `day`, or when nothing says which, only that time of it is left out → also `told`, what
 * was cancelled.
 *
 * With `all` (true): every one that waits, or that comes next on `day` → `count` and `text`. Then a repeating one ends too,
 * but for a `day`, where only that time of it is left out. They stay among the reminders that are done.
 */
class RemindersComplete(
    private val reminders: RemindersRepository,
    private val alarms: ReminderAlarms,
    private val zone: () -> ZoneId,
) : Builtin {
    override val id = "reminders.complete"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (Args.bool(args, "all") == true) return all(args, context)
        if (Args.bool(args, "cancel") == true) return cancel(args, context)
        val target = reminders.findPending(args, zone()) ?: return BuiltinResult.fail("reminder not found")
        if (context.dryRun) return BuiltinResult(data = target.toData(zone()))
        val updated = reminders.complete(target.id) ?: return BuiltinResult.fail("reminder not found")
        if (updated.done) alarms.cancel(updated.id) else alarms.schedule(updated)
        alarms.close(target.id)
        return BuiltinResult(
            data = target.toData(zone()),
            undo = {
                reminders.restore(target)
                alarms.schedule(target)
            },
        )
    }

    private suspend fun cancel(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val every = !Args.string(args, "every").isNullOrBlank()
        val target = reminders.findPending(args, zone()) { !every || it.repeat != ReminderRepeat.NONE }
            ?: return BuiltinResult.fail("reminder not found")
        val named = listOf("text", "at").any { arg ->
            Args.string(args, arg)?.trim().let {
                !it.isNullOrEmpty() &&
                    it !in NEXT
            }
        }
        val ofDay = !Args.string(args, "day").isNullOrBlank()
        // "תבטלו את התזכורת של מחר" is one time of a reminder that repeats, and one that is named goes with all its times.
        val once = target.repeat != ReminderRepeat.NONE && !every && (ofDay || !named)
        val at = target.at(zone())
        val time = HebrewDates.time(at.toLocalTime())
        val day = Agenda.dayLabel(at.toLocalDate(), context.now.toLocalDate())
        val told = when {
            target.repeat == ReminderRepeat.NONE -> "ביטלתי את התזכורת: ${target.text}, $day ב-$time."

            once -> "ביטלתי רק את הפעם של ${day.removePrefix("ב-").removePrefix("ב")} ב-$time: ${target.text}. " +
                "התזכורת עוד חוזרת ${target.everyLabel(zone())}."

            else -> "ביטלתי את התזכורת שחוזרת ${target.everyLabel(zone())} ב-$time: ${target.text}."
        }
        val data = target.toData(zone()) + ("told" to told)
        if (context.dryRun) return BuiltinResult(data = data)
        val next = if (once) reminders.complete(target.id)?.takeUnless { it.done } else null
        if (next != null) {
            alarms.schedule(next)
        } else {
            reminders.restore(target.copy(done = true, doneAt = context.now.millis(zone())))
            alarms.cancel(target.id)
        }
        alarms.close(target.id)
        return BuiltinResult(
            data = data,
            undo = {
                reminders.restore(target)
                alarms.schedule(target)
            },
        )
    }

    private suspend fun all(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val day = Args.string(args, "day")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        val targets = reminders.pendingNow().filter { day == null || it.at(zone()).toLocalDate() == day }
        if (targets.isEmpty()) return BuiltinResult.fail("no reminders")
        // "של מחר", "של יום ראשון".
        val label = day?.let { Agenda.dayLabel(it, context.now.toLocalDate()).removePrefix("ב-").removePrefix("ב") }
        val of = label?.let { " של $it" }.orEmpty()
        val data = mapOf(
            "count" to targets.size,
            "text" to if (targets.size == 1) "ביטלתי תזכורת אחת$of." else "ביטלתי ${targets.size} תזכורות$of.",
        )
        if (context.dryRun) return BuiltinResult(data = data)
        for (target in targets) {
            val next = if (day == null) null else reminders.complete(target.id)?.takeUnless { it.done }
            if (next != null) {
                alarms.schedule(next)
            } else {
                reminders.restore(target.copy(done = true, doneAt = context.now.millis(zone())))
                alarms.cancel(target.id)
            }
        }
        return BuiltinResult(
            data = data,
            undo = {
                targets.forEach {
                    reminders.restore(it)
                    alarms.schedule(it)
                }
            },
        )
    }
}

/** `reminders.snooze`: `id` or `text`, optional `minutes` (default 10) → `id`, `text`, `time`. Undo restores it. */
class RemindersSnooze(
    private val reminders: RemindersRepository,
    private val alarms: ReminderAlarms,
    private val zone: () -> ZoneId,
) : Builtin {
    override val id = "reminders.snooze"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val target = reminders.findPending(args, zone()) ?: return BuiltinResult.fail("reminder not found")
        val minutes = Args.long(args, "minutes")?.takeIf { it > 0 } ?: 10L
        if (context.dryRun) return BuiltinResult(data = target.toData(zone()))
        val changed = reminders.snooze(target.id, minutes)
        val snoozed = changed.firstOrNull() ?: return BuiltinResult.fail("reminder not found")
        changed.forEach(alarms::schedule)
        alarms.close(target.id)
        return BuiltinResult(
            data = snoozed.toData(zone()),
            undo = {
                // A repeating reminder was snoozed as a one-time copy: take the copy away too.
                if (snoozed.id != target.id) {
                    alarms.cancel(snoozed.id)
                    reminders.delete(snoozed.id)
                }
                reminders.restore(target)
                alarms.schedule(target)
            },
        )
    }
}

/**
 * `reminders.move`: another time for a reminder: the one that `id`, `text`, `at` or `day` finds, or with `which: rang` the
 * last one that came and was not done. The new time is `in` (seconds from now), `by` (seconds later than it was, or than now
 * when it has come), or `date` and `time`: without `time` its hour stays, and without `date` its day, or the next time that
 * hour comes when that is over → as `reminders.snooze`, and `once` (true) when it repeats and only this time moved. Undo
 * restores it.
 */
class RemindersMove(
    private val reminders: RemindersRepository,
    private val alarms: ReminderAlarms,
    private val zone: () -> ZoneId,
) : Builtin {
    override val id = "reminders.move"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val target = find(args, context.now) ?: return BuiltinResult.fail("reminder not found")
        val at = newTime(args, target.at(zone()), context.now) ?: return BuiltinResult.fail("missing or bad time")
        if (at.isBefore(context.now)) return BuiltinResult.fail("time is in the past")
        val once = mapOf("once" to (target.repeat != ReminderRepeat.NONE))
        if (context.dryRun) {
            return BuiltinResult(
                data = target.copy(triggerAt = at.millis(zone())).toData(zone()) + once,
            )
        }
        // Another day or hour is in place of the coming time, also when it is earlier. "in" may be of a time that rang.
        val instead = listOf("date", "time").any { Args.string(args, it) != null }
        val changed = reminders.remindAgain(target.id, at.atZone(zone()).toInstant(), instead)
        val moved = changed.firstOrNull() ?: return BuiltinResult.fail("reminder not found")
        changed.forEach(alarms::schedule)
        // It rang: its alert would stay, with buttons that are about the new time now.
        val rang = Args.string(args, "which") == RANG || !target.at(zone()).isAfter(context.now)
        if (rang) alarms.close(target.id)
        return BuiltinResult(
            data = moved.toData(zone()) + once,
            undo = {
                if (moved.id != target.id) {
                    alarms.cancel(moved.id)
                    reminders.delete(moved.id)
                }
                reminders.restore(target)
                alarms.schedule(target)
            },
        )
    }

    private suspend fun find(args: Map<String, Any?>, now: LocalDateTime): Reminder? {
        if (Args.string(args, "which") != RANG) return reminders.findPending(args, zone())
        val due = reminders.pendingNow().lastOrNull { !it.at(zone()).isAfter(now) }
        // A repeating reminder went on to its next time as soon as it rang: only its alert tells that it came.
        val (id, came) = alarms.shown() ?: return due
        val shown = reminders.get(id)?.takeIf { !it.done } ?: return due
        // One that came after it has no alert when it was swiped away.
        return if (due != null && due.triggerAt > came.toEpochMilli()) due else shown
    }

    private fun newTime(args: Map<String, Any?>, was: LocalDateTime, now: LocalDateTime): LocalDateTime? {
        Args.long(args, "in")?.let { return if (it > 0) now.plusSeconds(it) else null }
        Args.long(args, "by")?.let { return if (it > 0) maxOf(was, now).plusSeconds(it) else null }
        val date = Args.string(args, "date")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        val time = Args.string(args, "time")?.let { ParamValues.parseTime(it) }
        if (date != null) return date.atTime(time ?: was.toLocalTime())
        if (time == null) return null
        val sameDay = was.toLocalDate().atTime(time)
        val today = now.toLocalDate().atTime(time)
        return when {
            sameDay.isAfter(now) -> sameDay
            today.isAfter(now) -> today
            else -> today.plusDays(1)
        }
    }

    private companion object {
        const val RANG = "rang"
    }
}

private fun Reminder.at(zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(triggerAt), zone)
