package io.github.efrul.ozersheli.data.prefs

/** Which dates the calendar shows: both on every day, or one calendar only. */
enum class CalendarDates {
    BOTH,
    HEBREW,
    GREGORIAN,
    ;

    val hasHebrew: Boolean get() = this != GREGORIAN
    val hasGregorian: Boolean get() = this != HEBREW
}

/** "לוח שנה" in the settings (docs/design/screens.md §14). */
data class CalendarSettings(
    val dates: CalendarDates = CalendarDates.BOTH,
    /** A date is chosen by the Hebrew calendar at first; each choice can turn to the other one. */
    val pickHebrew: Boolean = true,
    /** The events of the phone's own calendars beside ours, once reading them is allowed. */
    val deviceEvents: Boolean = true,
    /** The reminders among the events. */
    val reminders: Boolean = true,
    /** How many minutes before a new event its alert comes; null for none. */
    val alert: Int? = DEFAULT_ALERT,
) {
    companion object {
        const val DEFAULT_ALERT = 30
    }
}
