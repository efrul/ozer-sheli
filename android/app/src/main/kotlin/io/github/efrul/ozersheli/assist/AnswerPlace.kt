package io.github.efrul.ozersheli.assist

import androidx.compose.runtime.Immutable

/**
 * Where what a tool changed lives in the app ("פתח" on a card, docs/design/screens.md §3): the screen, and on it the very
 * note, list, reminder or event when there is one to open ([id]).
 */
@Immutable
data class AnswerPlace(val screen: Screen, val id: Long? = null) {
    enum class Screen { NOTES, LISTS, REMINDERS, CALENDAR, MINYANIM }

    companion object {
        /** The place of what [toolId] did, by what it returned ([data]), or null when it has none. */
        fun of(toolId: String?, data: Map<String, Any?> = emptyMap()): AnswerPlace? {
            val id = (data["id"] as? Number)?.toLong()?.takeIf { it > 0 }
            return when (toolId) {
                null -> null

                "screen.note" -> AnswerPlace(Screen.NOTES, id)

                "screen.remind" -> AnswerPlace(Screen.REMINDERS, id)

                // What was deleted, or marked as done, has nothing to open but the list of the others.
                in GONE -> of(toolId.substringBefore('.') + ".")

                else -> when (toolId.substringBefore('.')) {
                    "notes" -> AnswerPlace(Screen.NOTES, id)

                    "reminders", "reminder" -> AnswerPlace(Screen.REMINDERS, id)

                    "lists", "list" -> AnswerPlace(Screen.LISTS, (data["listId"] as? Number)?.toLong())

                    // An event that went to the phone's calendar has no id of ours.
                    "calendar" -> id?.let { AnswerPlace(Screen.CALENDAR, it) }

                    "minyan" -> AnswerPlace(Screen.MINYANIM)

                    else -> null
                }
            }
        }

        private val GONE = setOf("notes.delete", "reminders.cancel")
    }
}
