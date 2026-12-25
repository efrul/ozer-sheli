package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.action.ShowWhen

/**
 * Checks "מתי להציע" (docs/design/screens.md §1): an action the user set a condition for is suggested while it holds,
 * and not by habits. The app asks the assistant's engine, which checks it with the tools of automations.
 */
interface SuggestionRules {
    /** Whether [show] holds now; null when it could not be checked. */
    suspend fun holds(show: ShowWhen): Boolean?

    /** Why it is suggested now, in a few words, for the line under its name ("עד 22:00"). */
    suspend fun why(show: ShowWhen): String

    /** Nothing ever holds. */
    object None : SuggestionRules {
        override suspend fun holds(show: ShowWhen): Boolean = false

        override suspend fun why(show: ShowWhen): String = ""
    }
}
