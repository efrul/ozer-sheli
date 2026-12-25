package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ShowWhen

/** When an action is suggested ("מתי להציע", docs/design/screens.md §1). */
sealed interface SuggestionTiming {
    /** By the hour, the day, what is done often and what happens on the phone ([SuggestionRanker]). */
    data object Habits : SuggestionTiming

    /** While [show] holds, and at no other time. */
    data class Condition(val show: ShowWhen) : SuggestionTiming

    data object Never : SuggestionTiming
}

/** An action that is suggested, or can be, and when it is. */
data class SuggestionChoice(
    val action: Action,
    val timing: SuggestionTiming,
    /** Why the ranking puts it where it is now, in a few words; empty when it does not rank it. */
    val hint: String = "",
    /** The ranking knows it. Any other action is suggested only by a condition. */
    val byHabits: Boolean = false,
    /** It is in "גישה מהירה", so the dashboard does not suggest it too. */
    val pinned: Boolean = false,
)
