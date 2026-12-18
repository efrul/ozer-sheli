package io.github.efrul.ozersheli.data.suggest

import java.time.Instant

/** What a suggestion does when tapped. Every surface runs it through the normal request flow. */
sealed interface SuggestionRun {
    /** Sends [text] to the assistant as if it was typed: the engine still asks to confirm sensitive tools. */
    data class Say(val text: String) : SuggestionRun

    /** Opens the assistant's keyboard with [prefill], for requests that need a few more words ("תזכורת …"). */
    data class Type(val prefill: String) : SuggestionRun
}

/** Screens of the app that a suggestion may open instead of its [SuggestionRun] when the app is already in front. */
enum class SuggestionScreen { NEW_NOTE, NEW_REMINDER, SHOPPING_LIST }

/**
 * An action that can be suggested.
 *
 * [icon] is an icon name for `OzerIcons.byName` (a tool id such as "phone.call", or a name such as "cart").
 * [screen], when set, is what the dashboard opens instead of [run]: there a full editor is one tap away, while the
 * assistant window and the widgets stay with the quick [run].
 */
data class SuggestedAction(
    val id: String,
    val label: String,
    val icon: String,
    val run: SuggestionRun,
    val screen: SuggestionScreen? = null,
)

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
    }
}

/** A ranked suggestion. [explanation] joins the strongest one or two reasons. */
data class RankedSuggestion(
    val action: SuggestedAction,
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
