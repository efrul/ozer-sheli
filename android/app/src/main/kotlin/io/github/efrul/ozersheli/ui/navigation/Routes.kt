package io.github.efrul.ozersheli.ui.navigation

import kotlinx.serialization.Serializable

/** Type-safe destinations (navigation-compose). Deep links from widgets and notifications map onto these. */
@Serializable
data object HomeRoute

@Serializable
data object NotesRoute

/** A note in the editor; id 0 is a new note. */
@Serializable
data class NoteRoute(val id: Long = 0L)

@Serializable
data class RemindersRoute(val create: Boolean = false)

@Serializable
data class ListsRoute(val create: Boolean = false)

@Serializable
data class ListRoute(val id: Long, val focusAdd: Boolean = false)

@Serializable
data object CustomizeRoute

@Serializable
data object SettingsRoute

/** The onboarding (docs/design/screens.md §11). */
@Serializable
data object OnboardingRoute

/** The updates screen (docs/platform/updates.md). [install]: from "הקישו להתקנה", install the downloaded version. */
@Serializable
data class UpdatesRoute(val install: Boolean = false)

/** History (docs/design/screens.md §13). */
@Serializable
data object HistoryRoute

/** The automations (docs/design/screens.md §7). */
@Serializable
data object AutomationsRoute

/** The manual automation editor (U18): a new automation, filled with [idea] when it starts from one (U44). */
@Serializable
data class AutomationEditRoute(val idea: String? = null)

/** One automation: its blocks, its runs, "הרצה עכשיו". */
@Serializable
data class AutomationRoute(val id: String)

/**
 * The editor of a personal action (U17); without [id], a new one. [said] is what followed "כשאני אומר" (U57): a name
 * and a request, for the new action.
 */
@Serializable
data class ActionEditRoute(val id: String? = null, val said: String? = null)

/** The log of the latest runs of every automation. */
@Serializable
data object AutomationRunsRoute

/** Stopwatch and timers (screens.md §16), on [tab]: 0 the stopwatch, 1 the timers. */
@Serializable
data class StopwatchRoute(val tab: Int = 0)

/** The zmanim of the day (screens.md §15, U23). */
@Serializable
data object ZmanimRoute

/** The calendar (screens.md §14, U21), on [date] (ISO, "" for today): a day tapped in the month widget (U34). */
@Serializable
data class CalendarRoute(val date: String = "")

/** A new event of our calendar on [date] (ISO, "" for today), or the one with [id] (screens.md §14, U22). */
@Serializable
data class EventRoute(val id: Long = 0L, val date: String = "")
