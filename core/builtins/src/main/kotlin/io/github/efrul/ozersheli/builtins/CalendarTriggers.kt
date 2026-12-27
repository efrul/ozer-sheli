package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

/*
 * Triggers of the calendar (docs/platform/automation.md §3): an event starts or ends, or a while before that, and the
 * calendar itself changes.
 */

/** An event with a time, for [TriggerCalendarEvent]. */
data class CalendarSlot(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime? = null,
    val location: String? = null,
)

/** The calendar that [TriggerCalendarEvent] waits for: the app's, or [EMPTY]. */
interface CalendarTimes {
    /** The events with a time that take place on [day]. */
    suspend fun on(day: LocalDate): List<CalendarSlot>

    /** Whether the phone's own calendars count too, and not only the assistant's. */
    suspend fun withPhone(): Boolean = true

    /** What the app still needs to read them: `READ_CALENDAR`, or nothing. */
    suspend fun permissions(): List<String> = emptyList()

    companion object {
        /** No events. */
        val EMPTY: CalendarTimes = object : CalendarTimes {
            override suspend fun on(day: LocalDate): List<CalendarSlot> = emptyList()
        }
    }
}

/** What the calendar's triggers watch, and what they answer so that the app follows the calendar for them. */
object CalendarWatch {
    /** The calendar changed: `state` is [ADDED], [CHANGED] or [REMOVED], and `title` the event's. */
    const val CHANGE = "calendar"

    /** No event to wait for by the clock: armed again when the calendar changes, and never an event by itself. */
    const val NONE_YET = "calendar.event"

    /** The field that tells the app to arm this trigger again when the calendar changes. */
    const val FOLLOWS = "follows"

    /** The value of [FOLLOWS]. */
    const val CALENDAR = "calendar"

    const val ADDED = "added"
    const val CHANGED = "changed"
    const val REMOVED = "removed"

    val STATES: Set<String> = setOf(ADDED, CHANGED, REMOVED)

    /** Whether [event], a change of the calendar, is the one that a trigger armed with [armed] waits for. */
    internal fun matches(armed: Map<String, Any?>, event: Map<String, Any?>): Boolean {
        if (event["watch"]?.toString() != CHANGE) return false
        val state = armed["state"]?.toString()
        if (state != null && state != event["state"]?.toString()) return false
        val words = armed["words"]?.toString() ?: return true
        return People.fold(words) in People.fold(event["title"]?.toString().orEmpty())
    }
}

/**
 * `trigger.calendar.event { edge, before, words }`: an event of the calendar starts (`edge: start`, the default) or ends
 * (`end`), or `before` (a duration) that time. `words` keeps the events whose title has them. All-day events have no
 * hour, so they are not among these.
 *
 * Answers as [TriggerTimeAt] does, and also `title`, `start`, `end` and `location` of the event, for `{trigger.…}`; two
 * events of the same moment come as one, with both titles. When there is none in the next [LOOK_AHEAD_DAYS] days it
 * answers what to watch instead. Either way `follows: calendar` tells the app to ask again when the calendar changes.
 */
class TriggerCalendarEvent(private val calendar: CalendarTimes = CalendarTimes.EMPTY) : Builtin {
    override val id: String = "trigger.calendar.event"

    private class Coming(val at: LocalDateTime, val slot: CalendarSlot)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val end = when (val edge = Args.text(args, "edge")?.lowercase()) {
            null, "start" -> false
            "end" -> true
            else -> throw ArgumentException("edge is start or end, not '$edge'")
        }
        val before = TriggerArgs.seconds(args, "before")
        if (before < 0) throw ArgumentException("before is how long before, not a negative time")
        val words = Args.text(args, "words")
        val text = describe(end, before, words, calendar.withPhone())
        val needed = calendar.permissions()
        val follows = mapOf(CalendarWatch.FOLLOWS to CalendarWatch.CALENDAR) +
            if (needed.isEmpty()) emptyMap() else mapOf("permissions" to needed)
        val coming = coming(end, before, words, context.now)
        if (coming.isEmpty()) {
            return@guarded BuiltinResult(data = mapOf("watch" to CalendarWatch.NONE_YET, "text" to text) + follows)
        }
        val first = coming.first()
        TriggerArgs.answer(
            zoned(first.at, context.zoned),
            context.now,
            text,
            follows + mapOf(
                "title" to HebrewText.join(coming.map { it.slot.title.ifBlank { "אירוע" } }.distinct()),
                "start" to Values.hm(first.slot.start.toLocalTime()),
                "end" to first.slot.end?.let { Values.hm(it.toLocalTime()) },
                "location" to first.slot.location,
            ),
        )
    }

    /** The events that come first after [now], all of one moment; empty when there is none soon. */
    private suspend fun coming(end: Boolean, before: Long, words: String?, now: LocalDateTime): List<Coming> {
        val wanted = words?.let(People::fold)
        var first: List<Coming> = emptyList()
        // An event is looked for on its own day, and what comes `before` it may be days earlier.
        var day = now.toLocalDate()
        val last = day.plusDays(LOOK_AHEAD_DAYS)
        while (!day.isAfter(last)) {
            val best = first.firstOrNull()?.at
            if (best != null && day.atStartOfDay().minusSeconds(before).isAfter(best)) break
            val found = calendar.on(day)
                .filter { wanted == null || wanted in People.fold(it.title) }
                .mapNotNull { slot ->
                    (if (end) slot.end else slot.start)?.let { Coming(it.minusSeconds(before), slot) }
                }
                .filter { it.at.isAfter(now) }
            val all = first + found
            val at = all.minOfOrNull { it.at }
            first = all.filter { it.at == at }.distinctBy { it.slot }
            day = day.plusDays(1)
        }
        return first
    }

    private fun zoned(at: LocalDateTime, now: ZonedDateTime): ZonedDateTime = at.atZone(now.zone)

    /** "10 דקות לפני כל אירוע ביומן", "כשנגמר אירוע ביומן: חוג". */
    private fun describe(end: Boolean, before: Long, words: String?, phone: Boolean): String {
        val event = "אירוע " + (words?.let { "עם המילים \"$it\" " } ?: "") +
            if (phone) "ביומן" else "ביומן של העוזר"
        return when {
            before == 0L -> (if (end) "כשנגמר " else "כשמתחיל ") + event
            end -> "${HebrewText.duration(before)} לפני הסוף של כל $event"
            else -> "${HebrewText.duration(before)} לפני כל $event"
        }
    }

    private companion object {
        /** How far an event is looked for. One that comes later is found when the calendar changes, or by then. */
        const val LOOK_AHEAD_DAYS = 35L
    }
}

/**
 * `condition.calendar.event { words }`: whether an event of the calendar with an hour takes place now; `words` keeps those
 * whose title has them. One without an end takes [USUAL_LENGTH]. Answers `value`, `text` ("בזמן אירוע ביומן"), `title`
 * while it holds, and `permissions`. A dry run reads nothing, as the device conditions.
 */
class ConditionCalendarEvent(private val calendar: CalendarTimes = CalendarTimes.EMPTY) : Builtin {
    override val id: String = "condition.calendar.event"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val words = Args.text(args, "words")
        val text = "בזמן אירוע " + words?.let { "עם המילים \"$it\" " }.orEmpty() +
            if (calendar.withPhone()) "ביומן" else "ביומן של העוזר"
        val needed = calendar.permissions()
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text, permissions = needed)
        val now = context.now
        val today = now.toLocalDate()
        val wanted = words?.let(People::fold)
        // One that began yesterday evening may still go on.
        val event = (calendar.on(today.minusDays(1)) + calendar.on(today)).firstOrNull { slot ->
            val end = slot.end ?: slot.start.plus(USUAL_LENGTH)
            !now.isBefore(slot.start) && now.isBefore(end) && (wanted == null || wanted in People.fold(slot.title))
        }
        // The assistant's own events are read without a permission, and one of them is enough.
        if (event == null && needed.isNotEmpty()) return@guarded BuiltinResult.fail("permission ${needed.first()}")
        DeviceConditions.answer(event != null, text, mapOf("title" to event?.title), needed)
    }

    private companion object {
        val USUAL_LENGTH: Duration = Duration.ofHours(1)
    }
}

/**
 * `trigger.calendar.change { state, words }`: an event was added to the calendar (`added`), changed (its title, its time
 * or its place) or taken out of it (`removed`); without `state`, any of them. `words` keeps the events whose title has
 * them, but not with `removed`: the app does not keep what the events were called. Answers what to watch: `watch: calendar`.
 */
class TriggerCalendarChange(private val calendar: CalendarTimes = CalendarTimes.EMPTY) : Builtin {
    override val id: String = "trigger.calendar.change"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = Args.text(args, "state")?.lowercase()?.takeIf { it != "any" }
        if (state != null && state !in CalendarWatch.STATES) {
            throw ArgumentException("state is one of ${CalendarWatch.STATES.joinToString(", ")}, not '$state'")
        }
        val words = Args.text(args, "words")
        if (words != null && state == CalendarWatch.REMOVED) {
            throw ArgumentException("what a removed event was called is not known, so it takes no words")
        }
        val about = words?.let { " עם המילים \"$it\"" }.orEmpty()
        DeviceArgs.answer(
            CalendarWatch.CHANGE,
            when (state) {
                CalendarWatch.ADDED -> "כשנוסף אירוע$about ליומן"
                CalendarWatch.CHANGED -> "כשמשתנה אירוע$about ביומן"
                CalendarWatch.REMOVED -> "כשנמחק אירוע$about מהיומן"
                else -> if (words == null) "כשמשתנה משהו ביומן" else "כשמשתנה אירוע$about ביומן"
            },
            mapOf("state" to state, "words" to words, CalendarWatch.FOLLOWS to CalendarWatch.CALENDAR),
            calendar.permissions(),
        )
    }
}
