package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.SaidName
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.EventRepeat
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.ui.calendar.CalendarModel
import io.github.efrul.ozersheli.ui.calendar.EventDraft
import io.github.efrul.ozersheli.ui.calendar.dayStart
import io.github.efrul.ozersheli.ui.calendar.draftOf
import io.github.efrul.ozersheli.ui.calendar.eventOf
import io.github.efrul.ozersheli.ui.calendar.forWholeDay
import io.github.efrul.ozersheli.ui.calendar.startingAt
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * `events.change`: cancels an event of the assistant's own calendar (`do: delete`) or moves it (`do: move`). It is found
 * by its name (`text`, [SaidName]), its day (`day`) and its hour (`at`), any of them, and is the next one of that name; by
 * its day alone it has to be the only one there. `date` and `time` are when it moves to, and `by` (seconds) how much
 * later, or sooner (`do: earlier`). It stays as long as it was, with its alerts. `do: longer` and `do: shorter` change
 * how long it is, by `by` or to `length` (seconds), also while it goes on.
 *
 * What was written for several days at once ("חופשה מיום ראשון עד יום חמישי") is cancelled and moved with all the days
 * that are left of it, unless one of them is said by `day`.
 *
 * It fails, and says so, for what it can't change alone: an event that repeats (one day of it, or all?), and an event of
 * the phone's calendars, which are only read (ADR-0020). Undo brings the event back.
 */
class EventsChange(
    private val events: EventsRepository,
    private val zone: () -> ZoneId,
    private val changed: suspend () -> Unit = {},
) : Builtin {
    override val id = "events.change"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val doing = Args.string(args, "do")
        val length = doing in LENGTHS
        val found = find(args, context.now, length) ?: return BuiltinResult.fail("no such event")
        if (found.repeat != EventRepeat.NONE) return BuiltinResult.fail("a repeating event")
        val was = draftOf(found, zone())
        val days = if (length || Args.string(args, "day") != null) listOf(found) else daysOf(found, was)
        if (doing == DELETE) {
            if (!context.dryRun) {
                days.forEach { events.delete(it.id) }
                changed()
            }
            val last = was.date.plusDays(days.size - 1L)
            return result(was, context, last) { days.forEach { events.restore(it) } }
        }
        val draft = (if (length) lasting(was, args, doing) else moved(was, args, doing))
            ?: return BuiltinResult.fail("missing or bad time")
        val start = draft.date.atTime(if (draft.allDay) LocalTime.MAX else draft.start)
        val last = if (length) start + lengthOf(draft) else start
        if (last.isBefore(context.now)) return BuiltinResult.fail("time is in the past")
        if (!context.dryRun) {
            days.forEachIndexed { n, event ->
                // The days after the first keep what is their own: a note, and that only the first has an alert.
                val day = if (n == 0) draft else draftOf(event, zone())
                val on = draft.date.plusDays(n.toLong())
                val placed = day.copy(date = on, allDay = draft.allDay, start = draft.start, end = draft.end)
                events.save(eventOf(placed, event, zone()))
            }
            changed()
        }
        return result(draft, context, last = draft.date.plusDays(days.size - 1L)) { days.forEach { events.save(it) } }
    }

    /**
     * [first], which [draft] is, and the days after it that were written with it: "חופשה מיום ראשון עד יום חמישי" is an
     * event of each day (`events.add` with `last`), and one thing to whoever cancels or moves it. The same name on the
     * next day that was written another time is another event.
     */
    private suspend fun daysOf(first: CalendarEvent, draft: EventDraft): List<CalendarEvent> {
        val zone = zone()
        val after = events.between(dayStart(draft.date, zone), dayStart(draft.date.plusDays(MOST_DAYS), zone)).filter {
            it.title == first.title && it.repeat == EventRepeat.NONE && it.allDay == first.allDay &&
                abs(it.createdAt - first.createdAt) <= WRITTEN_AT_ONCE
        }.associateBy { draftOf(it, zone).date }
        return listOf(first) + generateSequence(draft.date.plusDays(1)) { it.plusDays(1) }
            .map { day -> after[day]?.takeIf { it.allDay || draftOf(it, zone).start == draft.start } }
            .takeWhile { it != null }.filterNotNull()
    }

    private suspend fun find(args: Map<String, Any?>, now: LocalDateTime, length: Boolean): CalendarEvent? {
        val text = Args.string(args, "text")
        val at = Args.string(args, "at")?.let(Values::parseTime)
        val day = Args.string(args, "day")?.let(Values::parseDate)
        if (text == null && day == null) return null
        val zone = zone()
        val from = day ?: now.toLocalDate()
        val until = if (day == null) from.plusDays(LOOK_FOR_DAYS) else day.plusDays(1)
        val wanted = events.between(dayStart(from, zone), dayStart(until, zone)).filter { event ->
            val draft = draftOf(event, zone)
            (text == null || SaidName.isIn(text, event.title)) &&
                (at == null || (!event.allDay && draft.start == at)) &&
                // What was this morning is not the next one, unless it was asked for by its day.
                (day != null || event.repeat != EventRepeat.NONE || !isOver(draft, now, length))
        }
        val days = CalendarModel.occurrences(wanted, from, until, zone).toSortedMap()
        val first = days.values.firstOrNull() ?: return null
        return if (text == null) first.singleOrNull() else first.minBy { it.startAt }
    }

    /** Whether it has begun, or, to change how long it is ([length]), has ended. */
    private fun isOver(draft: EventDraft, now: LocalDateTime, length: Boolean): Boolean {
        if (draft.allDay) return false
        val start = draft.date.atTime(draft.start)
        return (if (length) start + lengthOf(draft) else start).isBefore(now)
    }

    /** How long it is, also past midnight; an hour when no end was written, as `range: free` takes it to be. */
    private fun lengthOf(draft: EventDraft): Duration {
        val length = draft.end?.let { Duration.between(draft.start, it) } ?: return Duration.ofHours(1)
        return if (length.isNegative) length.plusDays(1) else length
    }

    private fun lasting(was: EventDraft, args: Map<String, Any?>, doing: String?): EventDraft? {
        if (was.allDay) return null
        val by = Args.long(args, "by")?.takeIf { it > 0 }
        val seconds = when {
            by == null -> Args.long(args, "length") ?: return null
            doing == SHORTER -> lengthOf(was).seconds - by
            else -> lengthOf(was).seconds + by
        }
        return if (seconds in 1 until DAY) was.copy(end = was.start.plusSeconds(seconds)) else null
    }

    private fun moved(was: EventDraft, args: Map<String, Any?>, doing: String?): EventDraft? {
        val date = Args.string(args, "date")?.let(Values::parseDate)
        val hours = Args.string(args, "time")?.let(ParamValues::parseTimes).orEmpty()
        val asSaid = date != null || was.allDay || hours.size < 2
        val time = if (asSaid) hours.firstOrNull() else nearest(hours, was, doing)
        val by = Args.long(args, "by")?.takeIf { it > 0 }?.let { if (doing == EARLIER) -it else it }
        return when {
            by != null -> {
                val start = was.date.atTime(if (was.allDay) LocalTime.MIDNIGHT else was.start).plusSeconds(by)
                // A whole day moves by whole days.
                if (was.allDay && start.toLocalTime() != LocalTime.MIDNIGHT) return null
                startingAt(was, start.toLocalTime()).copy(date = start.toLocalDate())
            }

            time != null -> {
                val draft = if (was.allDay) forWholeDay(was, allDay = false, usual = null) else was
                startingAt(draft, time).copy(date = date ?: was.date)
            }

            date != null -> was.copy(date = date)

            else -> null
        }
    }

    /**
     * Which of the [hours] "לשמונה" is, on the same day: the one nearer the hour that the event has, "תדחו את הפגישה של
     * ארבע לשמונה" to the evening; and to have it sooner, one that is sooner.
     */
    private fun nearest(hours: List<LocalTime>, was: EventDraft, doing: String?): LocalTime {
        val sooner = hours.filter { it < was.start }.takeIf { doing == EARLIER && it.isNotEmpty() }
        return (sooner ?: hours).minBy { abs(it.toSecondOfDay() - was.start.toSecondOfDay()) }
    }

    /** → `id`, `title`, `date`, `time`, `until`, and `when` ("מחר ב-10:00", "ביום חמישי", "ממחר עד יום שישי, …"). */
    private fun result(
        draft: EventDraft,
        context: BuiltinContext,
        last: LocalDate,
        back: suspend () -> Unit,
    ): BuiltinResult {
        val today = context.now.toLocalDate()
        val several = last > draft.date
        val at = when {
            several -> EventsAdd.hours(draft)
            draft.allDay -> ""
            else -> " ב-${Values.hm(draft.start)}"
        }
        val day = if (several) EventsAdd.fromTo(draft.date, last, today) else HebrewText.relativeDay(draft.date, today)
        val hebrew = if (draft.hebrew && !several) ", ${HebrewDates(true).format(draft.date, withYear = false)}" else ""
        return BuiltinResult(
            data = mapOf(
                "id" to draft.id,
                "title" to draft.title,
                "date" to draft.date.toString(),
                "time" to if (draft.allDay) null else Values.hm(draft.start),
                "until" to if (draft.allDay) null else draft.end?.let(Values::hm),
                "when" to day + hebrew + at,
            ),
            undo = if (context.dryRun) {
                null
            } else {
                {
                    back()
                    changed()
                }
            },
        )
    }

    private companion object {
        const val DELETE = "delete"
        const val EARLIER = "earlier"
        const val SHORTER = "shorter"
        val LENGTHS = setOf("longer", SHORTER)
        const val DAY = 86_400L

        /** As `events.add` writes at most, and how long after the first of them the last may be written (ms). */
        const val MOST_DAYS = 31L
        const val WRITTEN_AT_ONCE = 5_000L

        /** A year and a leap month, as `calendar.events` looks. */
        const val LOOK_FOR_DAYS = 400L
    }
}
