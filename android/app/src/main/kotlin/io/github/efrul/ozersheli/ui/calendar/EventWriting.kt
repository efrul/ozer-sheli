package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.runtime.saveable.listSaver
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.slots.SaidWhen

/**
 * An event being written. [draft] is what it started with and what was chosen by hand, and its title is the whole line
 * of the name field (`FreeLine`). [said] is what that line says of when a new event is ("פגישה עם דני מחר בשתיים"); null
 * for an event that is there already, whose name is only a name. What was chosen by hand ([byHand]) wins over it, and
 * what is deleted from the line goes back to what it was.
 */
internal data class EventWriting(
    val draft: EventDraft,
    val said: SaidWhen? = null,
    val byHand: Set<Part> = emptySet(),
    /** The alert that the settings give a new event, for one that turns out to be for the whole day, or not. */
    val usual: Int? = CalendarSettings.DEFAULT_ALERT,
) {
    /** What the line can say, each apart: a day chosen by hand leaves the hour to the line. */
    enum class Part { DATE, BASIS, HOURS, REPEAT }

    /** The event as the editor shows it. */
    val shown: EventDraft
        get() {
            val said = said ?: return onMonthEnd(draft)
            var event = draft
            if (Part.DATE !in byHand) said.date?.let { event = event.copy(date = it) }
            if (Part.BASIS !in byHand) said.calendar?.let { event = withBasis(event, it == SaidCalendar.HEBREW) }
            if (Part.HOURS !in byHand) event = withHours(event, said)
            if (Part.REPEAT !in byHand) said.repeat?.let { event = event.copy(repeat = nameOf(it, event.hebrew)) }
            return onMonthEnd(event)
        }

    private fun withHours(event: EventDraft, said: SaidWhen): EventDraft {
        val time = said.time
        val wholeDay = if (time != null) false else said.wholeDay || event.allDay
        val fitting = if (event.allDay == wholeDay) event else forWholeDay(event, wholeDay, usual)
        return if (time == null) fitting else fitting.copy(start = time, end = said.end)
    }

    /** After the editor changed the event to [to]: what is different from what it showed was chosen by hand. */
    fun changed(to: EventDraft): EventWriting {
        val from = shown
        val hand = byHand + buildSet {
            if (to.date != from.date) add(Part.DATE)
            if (to.hebrew != from.hebrew) add(Part.BASIS)
            if (to.allDay != from.allDay || to.start != from.start || to.end != from.end) add(Part.HOURS)
            // The other calendar changes the repeat with it.
            if (to.repeat != from.repeat && to.hebrew == from.hebrew) add(Part.REPEAT)
        }
        val hours = if (Part.HOURS in hand) to else draft
        return copy(
            draft = to.copy(
                date = if (Part.DATE in hand) to.date else draft.date,
                hebrew = if (Part.BASIS in hand) to.hebrew else draft.hebrew,
                allDay = hours.allDay,
                start = hours.start,
                end = hours.end,
                repeat = if (Part.REPEAT in hand || Part.BASIS in hand) to.repeat else draft.repeat,
                alerts = if (Part.HOURS in hand || to.alerts != from.alerts) to.alerts else draft.alerts,
            ),
            byHand = hand,
        )
    }

    companion object {
        /** For when the screen is turned over: [said] is read again from the line. */
        val Saver = listSaver<EventWriting?, Any?>(
            save = { writing -> writing?.let { listOf(it.draft, ArrayList(it.byHand), it.usual) }.orEmpty() },
            restore = { (draft, byHand, usual) ->
                EventWriting(
                    draft = draft as EventDraft,
                    byHand = (byHand as List<*>).filterIsInstance<Part>().toSet(),
                    usual = usual as Int?,
                )
            },
        )

        private fun nameOf(repeat: SaidWhen.Repeat, hebrew: Boolean): String = when (repeat) {
            SaidWhen.Repeat.YEARLY -> if (hebrew) "HEBREW_YEARLY" else "YEARLY"
            else -> repeat.name
        }
    }
}
