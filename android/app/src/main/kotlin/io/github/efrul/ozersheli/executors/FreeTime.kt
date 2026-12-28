package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.events.DayPlan
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * When a day is free, by the events of its [DayPlan]: `calendar.events` with `range: free`. An event with no end takes an
 * hour, and one of the whole day takes no hours and is only told: a birthday leaves the day free.
 */
internal object FreeTime {
    private val MORNING = LocalTime.of(8, 0)
    private val NIGHT = LocalTime.of(22, 0)
    private val SHORTEST = Duration.ofMinutes(30)
    private const val AN_HOUR = 1L
    private const val NO_HOURS = "אין אירועים עם שעה."

    private data class Busy(val from: LocalTime, val until: LocalTime, val title: String)

    /** "מחר פנוי עד 10:00, מ-11:00 עד 19:30 ומ-21:00.", or of one hour: "מחר ב-17:00 אין כלום ביומן.". */
    fun text(plan: DayPlan, at: LocalTime?, now: LocalDateTime): String {
        val day = Agenda.dayLabel(plan.date, now.toLocalDate())
        val busy = plan.entries.mapNotNull(::busy).sortedBy { it.from }
        val allDay = plan.entries.filter {
            busy(it) == null
        }.joinToString(", ") { it.title.ifBlank { Agenda.UNTITLED } }
        val also = if (allDay.isEmpty()) "" else "\nכל היום: $allDay."
        if (at != null) return at(day, busy, at) + also
        if (busy.isEmpty()) {
            return (if (allDay.isEmpty()) "$day אין אירועים ביומן." else "$day $NO_HOURS") +
                also
        }
        val from = if (plan.date ==
            now.toLocalDate()
        ) {
            maxOf(MORNING, now.toLocalTime().truncatedTo(ChronoUnit.MINUTES))
        } else {
            MORNING
        }
        val free = gaps(busy, from).map { (start, end) ->
            when {
                end == NIGHT -> "מ-${Values.hm(start)}"
                start == from -> "עד ${Values.hm(end)}"
                else -> "מ-${Values.hm(start)} עד ${Values.hm(end)}"
            }
        }
        return when {
            free.isEmpty() -> "$day אין ביומן חצי שעה פנויה עד ${Values.hm(NIGHT)}."
            free.size == 1 -> "$day פנוי ${free.single()}."
            else -> "$day פנוי ${free.dropLast(1).joinToString(", ")} ו${free.last()}."
        } + also
    }

    /**
     * "אין אירועים היום, מחר וביום רביעי." and then each of the other days of [days] as [text] tells it; [label] is what
     * they are together ("בשבוע הקרוב").
     */
    fun week(days: List<DayPlan>, label: String, now: LocalDateTime): String {
        val (busy, empty) = days.partition { it.entries.isNotEmpty() }
        if (busy.isEmpty()) return "$label אין אירועים ביומן."
        // One line a day, also with something that takes all of it: a line of its own would not say of which day it is.
        val told = busy.map { plan ->
            val lines = text(plan, null, now).lines()
            val allDay = lines.getOrNull(1) ?: return@map lines.single()
            if (lines[0].endsWith(NO_HOURS)) {
                lines[0].removeSuffix(NO_HOURS) + allDay
            } else {
                "${lines[0].trimEnd('.')} (${allDay.trimEnd('.')})."
            }
        }
        if (empty.isEmpty()) return told.joinToString("\n")
        val names = empty.map { Agenda.dayLabel(it.date, now.toLocalDate()) }
        return (listOf("אין אירועים ${hebrewJoin(names)}.") + told).joinToString("\n")
    }

    private fun at(day: String, busy: List<Busy>, at: LocalTime): String {
        val hour = "$day ב-${Values.hm(at)}"
        val taken = busy.firstOrNull { it.from <= at && at < it.until }
        if (taken != null) return "$hour יש ביומן: ${taken.title}, עד ${Values.hm(taken.until)}."
        val next = busy.firstOrNull { it.from > at } ?: return "$hour אין כלום ביומן."
        return "$hour אין כלום ביומן. ב-${Values.hm(next.from)} יש: ${next.title}."
    }

    /** The times from [from] to [NIGHT] that nothing of [busy] takes, of [SHORTEST] or more. */
    private fun gaps(busy: List<Busy>, from: LocalTime): List<Pair<LocalTime, LocalTime>> {
        var free = from
        val gaps = mutableListOf<Pair<LocalTime, LocalTime>>()
        for (event in busy) {
            gaps += free to minOf(event.from, NIGHT)
            free = maxOf(free, event.until)
        }
        gaps += free to NIGHT
        return gaps.filter { (start, end) -> start < end && Duration.between(start, end) >= SHORTEST }
    }

    private fun busy(entry: DayEntry): Busy? {
        // One that goes on from the day before has no hour to begin at here, and one of the whole day none to end at too.
        if (entry.time == null && entry.until == null) return null
        val from = entry.time ?: LocalTime.MIN
        val until = when {
            entry.endsLater -> LocalTime.MAX
            entry.until != null -> entry.until
            else -> from.plusHours(AN_HOUR).takeIf { it > from } ?: LocalTime.MAX
        }
        return Busy(from, until, entry.title.trim().trimEnd('.').ifEmpty { Agenda.UNTITLED })
    }
}
