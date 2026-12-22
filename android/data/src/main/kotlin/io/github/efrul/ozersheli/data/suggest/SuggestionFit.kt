package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.action.Action

/**
 * Whether a suggested action has something to do on this phone (docs/design/screens.md §1): the shopping list is
 * suggested once there is one, and "תפתחו וואטסאפ" while WhatsApp is installed. It is asked of every suggestion each
 * time the list is ranked, so it says at once what it can ([known]) and takes its time only when it has to ([fits]).
 */
interface SuggestionFit {
    /** Whether [action] fits; null when only [fits] can tell. */
    suspend fun known(action: Action): Boolean?

    suspend fun fits(action: Action): Boolean

    /** Everything fits. */
    object Always : SuggestionFit {
        override suspend fun known(action: Action): Boolean = true

        override suspend fun fits(action: Action): Boolean = true
    }
}
