package io.github.efrul.ozersheli.ui.navigation

import kotlinx.serialization.Serializable

/** Type-safe destinations (navigation-compose). Deep links from widgets and notifications map onto these. */
@Serializable
data object HomeRoute

/** The notes and the lists, in one place (screens.md §4). */
@Serializable
data object NotesRoute

/** A note in the editor; id 0 is a new note. With [dictate] it listens at once, for the words to write in it. */
@Serializable
data class NoteRoute(val id: Long = 0L, val dictate: Boolean = false)

/** The reminders; with [create] a new one, on [date] (ISO, "" for the next hour), or the one with [id] in its editor. */
@Serializable
data class RemindersRoute(val create: Boolean = false, val id: Long = 0L, val date: String = "")

/** The same place, on the lists; with [create] it asks for the name of a new one. */
@Serializable
data class ListsRoute(val create: Boolean = false)

/**
 * One list, which is a note, by the note's [id], ready to add to it by the keyboard ([focusAdd]) or by voice ([dictate]).
 * One that is gone leads to all of them, and not to a new note as [NoteRoute] does.
 */
@Serializable
data class ListRoute(val id: Long, val focusAdd: Boolean = false, val dictate: Boolean = false) {
    companion object {
        /** In place of an [id]: the shopping list, which the screen finds by its name, or makes. */
        const val SHOPPING = -2L
    }
}

@Serializable
data object CustomizeRoute

/** "המסך הראשי" in the settings: the dashboard's order, and what is in each part (screens.md §1). */
@Serializable
data object HomeSetupRoute

/** What is suggested in "מתאים לעכשיו", and when (screens.md §1). */
@Serializable
data object SuggestionsRoute

/** "ווידג'טים ואייקונים" in the settings: what can be put on the phone's home screen (screens.md §12). */
@Serializable
data object PhoneIconsRoute

@Serializable
data object SettingsRoute

/** The onboarding (docs/design/screens.md §11). */
@Serializable
data object OnboardingRoute

/** The updates screen (docs/platform/updates.md). [install]: from "הקישו להתקנה", install the downloaded version. */
@Serializable
data class UpdatesRoute(val install: Boolean = false)

/** "מה חדש": what changed in every version (docs/design/screens.md §12). */
@Serializable
data object ChangelogRoute

/** "בדיקת ההבנה": what a request means, and the built-in test (docs/design/screens.md §9). */
@Serializable
data object UnderstandingRoute

/** What is in the app of others, and the license of each (docs/design/screens.md §12). */
@Serializable
data object LicensesRoute

/** The license of the component called [name]. */
@Serializable
data class LicenseRoute(val name: String)

/** History (docs/design/screens.md §13). */
@Serializable
data object HistoryRoute

/** The automations (docs/design/screens.md §7). */
@Serializable
data object AutomationsRoute

/**
 * The page of a new automation (U18), filled from [idea], a sentence or a ready idea (U44), when it starts from one.
 * With [command] it is a new command of the user's own (docs/platform/automation.md §3.2): what followed "כשאני אומר",
 * or "" for an empty one. With [action] it does what that personal action does (U45, "להפעיל לבד"). With [waiting], a
 * token of the engine, it is the one that "לשמור אוטומציה?" asked about, or [idea] when it does not wait anymore.
 */
@Serializable
data class AutomationEditRoute(
    val idea: String? = null,
    val command: String? = null,
    val action: String? = null,
    val waiting: String? = null,
)

/** The page of one automation, to see and to change it. */
@Serializable
data class AutomationRoute(val id: String)

/** The editor of a personal action (U17); without [id], a new one. */
@Serializable
data class ActionEditRoute(val id: String? = null)

/** Stopwatch and timers (screens.md §16), on [tab]: 0 the stopwatch, 1 the timers. */
@Serializable
data class StopwatchRoute(val tab: Int = 0)

/** The zmanim of [date] (ISO, "" for today; screens.md §15, U23): a day of the calendar opens its own. */
@Serializable
data class ZmanimRoute(val date: String = "")

/** The prayers of the user's synagogues (screens.md §19). */
@Serializable
data object MinyanimRoute

/** A synagogue of the user's to change, or a new one without [id]. */
@Serializable
data class ShulRoute(val id: Long = 0L)

/** The skill packs (screens.md §8): what is installed, by topic, updates, and a pack from a file. */
@Serializable
data object PacksRoute

/** The calendar (screens.md §14, U21), on [date] (ISO, "" for today): a day tapped in the month widget (U34). */
@Serializable
data class CalendarRoute(val date: String = "")

/** A new event of our calendar on [date] (ISO, "" for today), or the one with [id] (screens.md §14, U22). */
@Serializable
data class EventRoute(val id: Long = 0L, val date: String = "")
