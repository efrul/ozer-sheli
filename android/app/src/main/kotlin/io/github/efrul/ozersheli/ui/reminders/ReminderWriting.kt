package io.github.efrul.ozersheli.ui.reminders

import androidx.compose.runtime.saveable.listSaver
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.slots.HebrewDateTimes
import io.github.efrul.ozersheli.nlu.slots.SaidWhen
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * A reminder being written. [draft] is what it started with and what was chosen by hand, and its text is the whole line
 * of the field (`FreeLine`). [said] is what that line says of when to remind ("לקנות חלב מחר בשמונה"), null for a
 * reminder that is there already. What was chosen by hand ([byHand]) wins over it. [now] is when the editor opened.
 */
internal data class ReminderWriting(
    val draft: ReminderDraft,
    val now: LocalDateTime,
    val said: SaidWhen? = null,
    val byHand: Set<Part> = emptySet(),
) {
    enum class Part { DATE, TIME, REPEAT }

    /** The reminder as the editor shows it. */
    val shown: ReminderDraft
        get() {
            val said = said ?: return draft.onMonthEnd(now)
            var reminder = draft
            if (Part.TIME !in byHand) reminder = reminder.copy(time = said.time ?: timeOn(said.date) ?: draft.time)
            if (Part.DATE !in byHand) reminder = reminder.copy(date = said.date ?: dayOf(said) ?: draft.date)
            if (Part.REPEAT !in byHand) repeatOf(said)?.let { reminder = reminder.copy(repeat = it) }
            return reminder.onMonthEnd(now)
        }

    /** A day said without an hour is reminded of in its morning, as the assistant does; today, in the next hour. */
    private fun timeOn(date: LocalDate?) = HebrewDateTimes.DEFAULT_TIME.takeIf {
        date != null &&
            date > now.toLocalDate()
    }

    /** An hour said without a day is the next time it comes. */
    private fun dayOf(said: SaidWhen): LocalDate? {
        val today = now.toLocalDate()
        return said.time?.let { if (it > now.toLocalTime()) today else today.plusDays(1) }
    }

    private fun repeatOf(said: SaidWhen): ReminderRepeat? = when (said.repeat) {
        SaidWhen.Repeat.DAILY -> ReminderRepeat.DAILY

        SaidWhen.Repeat.WEEKLY -> ReminderRepeat.WEEKLY

        SaidWhen.Repeat.MONTHLY -> ReminderRepeat.MONTHLY

        SaidWhen.Repeat.MONTH_END -> ReminderRepeat.MONTH_END

        SaidWhen.Repeat.HEBREW_MONTHLY -> ReminderRepeat.HEBREW_MONTHLY

        SaidWhen.Repeat.HEBREW_MONTH_END -> ReminderRepeat.HEBREW_MONTH_END

        // A reminder comes back every year only by the Hebrew date.
        SaidWhen.Repeat.YEARLY -> ReminderRepeat.HEBREW_YEARLY.takeIf { said.calendar != SaidCalendar.GREGORIAN }

        null -> null
    }

    /** After the editor changed the reminder to [to]: what is different from what it showed was chosen by hand. */
    fun changed(to: ReminderDraft): ReminderWriting {
        val from = shown
        val hand = byHand + buildSet {
            if (to.date != from.date) add(Part.DATE)
            if (to.time != from.time) add(Part.TIME)
            if (to.repeat != from.repeat) add(Part.REPEAT)
        }
        return copy(
            draft = to.copy(
                date = if (Part.DATE in hand) to.date else draft.date,
                time = if (Part.TIME in hand) to.time else draft.time,
                repeat = if (Part.REPEAT in hand) to.repeat else draft.repeat,
            ),
            byHand = hand,
        )
    }

    companion object {
        /** For when the screen is turned over: [said] is read again from the line. */
        val Saver = listSaver<ReminderWriting, Any>(
            save = { listOf(it.draft, it.now, ArrayList(it.byHand)) },
            restore = { (draft, now, byHand) ->
                ReminderWriting(
                    draft = draft as ReminderDraft,
                    now = now as LocalDateTime,
                    byHand = (byHand as List<*>).filterIsInstance<Part>().toSet(),
                )
            },
        )
    }
}
