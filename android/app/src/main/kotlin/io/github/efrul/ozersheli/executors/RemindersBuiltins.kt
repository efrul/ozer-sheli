package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.reminders.ReminderScheduler
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Arms and cancels alarms; an interface so reminder builtins can be tested without AlarmManager. */
interface ReminderAlarms {
    fun schedule(reminder: Reminder)

    fun cancel(id: Long)
}

class SchedulerAlarms(private val scheduler: ReminderScheduler) : ReminderAlarms {
    override fun schedule(reminder: Reminder) = scheduler.schedule(reminder)

    override fun cancel(id: Long) = scheduler.cancel(id)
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

private fun repeatOf(value: String?): ReminderRepeat? = when (value?.trim()?.lowercase()) {
    null, "", "none", "once" -> ReminderRepeat.NONE
    "daily", "day", "every_day" -> ReminderRepeat.DAILY
    "weekdays", "workdays" -> ReminderRepeat.WEEKDAYS
    "weekly", "week" -> ReminderRepeat.WEEKLY
    "monthly", "month" -> ReminderRepeat.MONTHLY
    else -> null
}

/**
 * `reminders.create`: `text`, `when` (ISO-8601 date-time, `HH:mm`, or epoch millis), optional `repeat`
 * (`none`, `daily`, `weekdays`, `weekly`, `monthly`) → `id`, `text`, `epochMillis`, `time`, `date`. Fails for a
 * time more than a minute in the past. Undo deletes the reminder and its alarm.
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
        val at = Args.instant(args, "when", context.now, zone) ?: return BuiltinResult.fail("missing or bad time")
        val now = context.now.atZone(zone).toInstant()
        if (at.isBefore(now.minusSeconds(60))) return BuiltinResult.fail("time is in the past")
        val repeat = repeatOf(Args.string(args, "repeat")) ?: return BuiltinResult.fail("bad repeat")
        if (context.dryRun) {
            val preview = Reminder(text = text, triggerAt = at.toEpochMilli(), repeat = repeat, createdAt = 0)
            return BuiltinResult(data = preview.toData(zone))
        }
        val reminder = reminders.create(text, at, repeat)
        alarms.schedule(reminder)
        return BuiltinResult(
            data = reminder.toData(zone),
            undo = {
                alarms.cancel(reminder.id)
                reminders.delete(reminder.id)
            },
        )
    }
}

/**
 * `reminders.list`: optional `range` (`today`, `tomorrow`, `week`, `all`; default `week`) → `count`, `items`, and
 * `summary` when there are any ("יש 2 תזכורות: היום 20:00 להוציא כביסה, מחר 09:00 פגישה").
 */
class RemindersList(private val reminders: RemindersRepository, private val zone: () -> ZoneId) : Builtin {
    override val id = "reminders.list"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val zone = zone()
        val today = context.now.toLocalDate()
        val (from, to) = when (Args.string(args, "range")?.lowercase()) {
            "today" -> today.atStartOfDay() to today.plusDays(1).atStartOfDay()
            "tomorrow" -> today.plusDays(1).atStartOfDay() to today.plusDays(2).atStartOfDay()
            "all" -> LocalDateTime.MIN.plusYears(1) to LocalDateTime.MAX.minusYears(1)
            else -> today.atStartOfDay() to today.plusDays(8).atStartOfDay()
        }
        val items = reminders.pendingNow().filter { r ->
            val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(r.triggerAt), zone)
            !at.isBefore(from) && at.isBefore(to)
        }
        val data = mutableMapOf<String, Any?>("count" to items.size, "items" to items.map { it.toData(zone) })
        if (items.isNotEmpty()) {
            val lines = items.take(5).map { r ->
                val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(r.triggerAt), zone)
                val day = when (at.toLocalDate()) {
                    today -> "היום"
                    today.plusDays(1) -> "מחר"
                    else -> HebrewDates.weekday(at.toLocalDate())
                }
                "$day ${HebrewDates.time(at.toLocalTime())} ${r.text}"
            }
            data["summary"] = if (items.size == 1) {
                "יש תזכורת אחת: ${lines.first()}"
            } else {
                "יש ${items.size} תזכורות: ${lines.joinToString(", ")}"
            }
        }
        return BuiltinResult(data = data)
    }
}

/** Finds a pending reminder by `id`, or by words of its `text`; without either, the next one due. */
private suspend fun RemindersRepository.findPending(args: Map<String, Any?>): Reminder? {
    Args.long(args, "id")?.let { id -> return get(id)?.takeIf { !it.done } }
    val pending = pendingNow()
    val text = Args.string(args, "text") ?: return pending.firstOrNull()
    val key = HebrewText.normalize(text)
    return pending.firstOrNull { HebrewText.normalize(it.text) == key }
        ?: pending.firstOrNull {
            HebrewText.normalize(it.text).contains(key) ||
                key.contains(HebrewText.normalize(it.text))
        }
}

/**
 * `reminders.complete`: `id` or `text` → `id`, `text`. A repeating reminder moves to its next time. Undo puts the
 * reminder back as it was.
 */
class RemindersComplete(
    private val reminders: RemindersRepository,
    private val alarms: ReminderAlarms,
    private val zone: () -> ZoneId,
) : Builtin {
    override val id = "reminders.complete"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val target = reminders.findPending(args) ?: return BuiltinResult.fail("reminder not found")
        if (context.dryRun) return BuiltinResult(data = target.toData(zone()))
        val updated = reminders.complete(target.id) ?: return BuiltinResult.fail("reminder not found")
        if (updated.done) alarms.cancel(updated.id) else alarms.schedule(updated)
        return BuiltinResult(
            data = target.toData(zone()),
            undo = {
                reminders.restore(target)
                alarms.schedule(target)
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
        val target = reminders.findPending(args) ?: return BuiltinResult.fail("reminder not found")
        val minutes = Args.long(args, "minutes")?.takeIf { it > 0 } ?: 10L
        if (context.dryRun) return BuiltinResult(data = target.toData(zone()))
        val updated = reminders.snooze(target.id, minutes) ?: return BuiltinResult.fail("reminder not found")
        alarms.schedule(updated)
        return BuiltinResult(
            data = updated.toData(zone()),
            undo = {
                reminders.restore(target)
                alarms.schedule(target)
            },
        )
    }
}
