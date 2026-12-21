package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.action.Action
import java.time.Instant

/** Why a suggestion is where it is. [text] is one short Hebrew line for "למה זה מוצע?". */
data class SuggestionReason(
    val kind: Kind,
    val text: String,
    val weight: Double,
    /** A few words for the line under a tile's name ("4 פעמים בחודש", "כרגיל בשעה הזו"); [text] when it is short. */
    val short: String = text,
) {
    enum class Kind {
        PINNED,
        USED_OFTEN,
        USUAL_HOUR,
        USUAL_DAY,
        CHARGING,
        HEADPHONES,
        REMINDER_SOON,
        NO_ALARM,
        CANDLE_LIGHTING,
        TIME_OF_DAY,
        DAY_OF_WEEK,
        STARTER,

        /** A personal action's "מתי להציג" holds now (U17). */
        CONDITION,
    }
}

/** A ranked suggestion: an [Action] and why it is offered. [explanation] joins the strongest one or two reasons. */
data class RankedSuggestion(
    val action: Action,
    val score: Double,
    val reasons: List<SuggestionReason>,
    val pinned: Boolean = false,
) {
    val id: String get() = action.id

    val explanation: String get() = reasons.take(2).joinToString(" · ") { it.text }

    /** The strongest reason in a few words, for the line under the tile's name (docs/design/screens.md §1). */
    val hint: String get() = reasons.firstOrNull()?.short.orEmpty()
}

/**
 * What the device says right now, collected by the app (battery, audio, alarm clock, reminders) and handed to the
 * ranker, so the ranking itself stays pure and testable.
 */
data class SuggestionSignals(
    val charging: Boolean = false,
    val headphones: Boolean = false,
    /** The next alarm of the system clock app, or null when none is set. */
    val nextAlarm: Instant? = null,
    val nextReminder: UpcomingReminder? = null,
    /** The next candle lighting before Shabbat or a holiday in the coming week, at the app's zmanim place. */
    val candleLighting: Instant? = null,
)

data class UpcomingReminder(val text: String, val at: Instant)

/** Reads [SuggestionSignals] at a moment. The app implements it with Android services; tests pass fixed values. */
fun interface SuggestionSignalsSource {
    suspend fun read(now: Instant): SuggestionSignals
}
