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
import io.github.efrul.ozersheli.ui.calendar.CalendarModel
import io.github.efrul.ozersheli.ui.calendar.EventDraft
import io.github.efrul.ozersheli.ui.calendar.dayStart
import io.github.efrul.ozersheli.ui.calendar.draftOf
import io.github.efrul.ozersheli.ui.calendar.eventOf
import io.github.efrul.ozersheli.ui.calendar.forWholeDay
import io.github.efrul.ozersheli.ui.calendar.startingAt
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * `events.change`: cancels an event of the assistant's own calendar (`do: delete`) or moves it (`do: move`). It is found
 * by its name (`text`, [SaidName]), its day (`day`) and its hour (`at`), any of them, and is the next one of that name; by
 * its day alone it has to be the only one there. `date` and `time` are when it moves to, and `by` (seconds) how much
 * later. It stays as long as it was, with its alerts.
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
        val found = find(args, context.now) ?: return BuiltinResult.fail("no such event")
        if (found.repeat != EventRepeat.NONE) return BuiltinResult.fail("a repeating event")
        val was = draftOf(found, zone())
        if (Args.string(args, "do") == DELETE) {
            if (!context.dryRun) {
                events.delete(found.id)
                changed()
            }
            return result(was, context) { events.restore(found) }
        }
        val draft = moved(was, args) ?: return BuiltinResult.fail("missing or bad time")
        val start = draft.date.atTime(if (draft.allDay) LocalTime.MAX else draft.start)
        if (start.isBefore(context.now)) return BuiltinResult.fail("time is in the past")
        if (!context.dryRun) {
            events.save(eventOf(draft, found, zone()))
            changed()
        }
        return result(draft, context) { events.save(found) }
    }

    private suspend fun find(args: Map<String, Any?>, now: LocalDateTime): CalendarEvent? {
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
                (day != null || event.repeat != EventRepeat.NONE || !isOver(draft, now))
        }
        val days = CalendarModel.occurrences(wanted, from, until, zone).toSortedMap()
        val first = days.values.firstOrNull() ?: return null
        return if (text == null) first.singleOrNull() else first.minBy { it.startAt }
    }

    private fun isOver(draft: EventDraft, now: LocalDateTime): Boolean =
        !draft.allDay && draft.date.atTime(draft.start).isBefore(now)

    private fun moved(was: EventDraft, args: Map<String, Any?>): EventDraft? {
        val date = Args.string(args, "date")?.let(Values::parseDate)
        val time = Args.string(args, "time")?.let(Values::parseTime)
        val by = Args.long(args, "by")?.takeIf { it > 0 }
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

    /** → `id`, `title`, `date`, `time`, and `when` ("מחר ב-10:00", "ביום חמישי"). */
    private fun result(draft: EventDraft, context: BuiltinContext, back: suspend () -> Unit): BuiltinResult {
        val at = if (draft.allDay) "" else " ב-${Values.hm(draft.start)}"
        val day = HebrewText.relativeDay(draft.date, context.now.toLocalDate())
        val hebrew = if (draft.hebrew) ", ${HebrewDates(true).format(draft.date, withYear = false)}" else ""
        return BuiltinResult(
            data = mapOf(
                "id" to draft.id,
                "title" to draft.title,
                "date" to draft.date.toString(),
                "time" to if (draft.allDay) null else Values.hm(draft.start),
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

        /** A year and a leap month, as `calendar.events` looks. */
        const val LOOK_FOR_DAYS = 400L
    }
}
