package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.skills.ParamValues
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * `calendar.events`: the events of one day in the phone's calendars. `date` (today by default) → `count`, `items`
 * (`title`, `time`, `end`, `allDay`, `location`), `date`, `day` ("מחר") and `text`: a sentence with the count, then a
 * line for each event, all-day ones first ("מחר יש ביומן 2 אירועים.", "כל היום: יום הולדת לדנה.", "10:00 פגישה עם
 * רונית · קפה ג'ו."). Without `READ_CALENDAR` it fails with `permission android.permission.READ_CALENDAR`, and the
 * result card asks for the permission.
 */
class CalendarEvents(private val calendar: CalendarSource) : Builtin {
    override val id = "calendar.events"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CALENDAR)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val today = context.now.toLocalDate()
        val raw = Args.string(args, "date")
        val day = if (raw == null) today else parseDate(raw, context.now) ?: return BuiltinResult.fail("bad date: $raw")
        if (!calendar.canRead()) return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.READ_CALENDAR))
        val events = calendar.events(day)
        return BuiltinResult(
            data = mapOf(
                "count" to events.size,
                "items" to events.map { it.toData() },
                "date" to day.toString(),
                "day" to Agenda.dayLabel(day, today),
                "text" to Agenda.text(events, day, today),
            ),
        )
    }

    private fun parseDate(text: String, now: LocalDateTime): LocalDate? =
        Values.parseDate(text) ?: Values.parseDateTime(text)?.toLocalDate() ?: ParamValues.parseDate(text, now)

    private fun CalendarEntry.toData(): Map<String, Any?> = mapOf(
        "title" to title,
        "time" to if (allDay) null else HebrewDates.time(start.toLocalTime()),
        "end" to end?.let { HebrewDates.time(it.toLocalTime()) },
        "allDay" to allDay,
        "location" to location,
    )
}

/** The words of a day's agenda, as the card shows them and the assistant says them. */
internal object Agenda {
    /** Events after these are counted, not listed: a card, and speech, of more is too long to follow. */
    const val MAX_LISTED = 8

    private const val UNTITLED = "אירוע בלי כותרת"

    /**
     * "היום", "מחר", "מחרתיים", "אתמול", "ביום שלישי" (within a week either way: the calendar looks ahead, the call log
     * back), or "ב-22 בדצמבר".
     */
    fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
        today -> "היום"
        today.plusDays(1) -> "מחר"
        today.plusDays(2) -> "מחרתיים"
        today.minusDays(1) -> "אתמול"
        in today.plusDays(3)..today.plusDays(6) -> "ב" + HebrewDates.weekday(day)
        in today.minusDays(6)..today.minusDays(2) -> "ב" + HebrewDates.weekday(day)
        else -> "ב-" + HebrewDates.dayMonth(day)
    }

    fun text(events: List<CalendarEntry>, day: LocalDate, today: LocalDate): String {
        val label = dayLabel(day, today)
        val head = when (events.size) {
            0 -> return "$label אין אירועים ביומן."
            1 -> "$label יש ביומן אירוע אחד."
            else -> "$label יש ביומן ${events.size} אירועים."
        }
        val lines = events.take(MAX_LISTED).map { line(it, day) }
        val more = events.size - MAX_LISTED
        val tail = if (more > 0) listOf(if (more == 1) "ועוד אירוע אחד." else "ועוד $more אירועים.") else emptyList()
        return (listOf(head) + lines + tail).joinToString("\n")
    }

    /** "כל היום: יום הולדת לדנה.", "10:00 פגישה עם רונית · קפה ג'ו.", or "עד 09:00 משמרת." for one from the day before. */
    fun line(event: CalendarEntry, day: LocalDate): String {
        val title = event.title.trim().trimEnd('.', '!', '?').ifEmpty { UNTITLED }
        val where = event.location?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
        val end = event.end
        val time = when {
            event.allDay -> "כל היום:"

            event.start.toLocalDate().isBefore(day) && end != null && end.toLocalDate() == day ->
                "עד " + HebrewDates.time(end.toLocalTime())

            event.start.toLocalDate().isBefore(day) -> "כל היום:"

            else -> HebrewDates.time(event.start.toLocalTime())
        }
        return "$time $title$where."
    }
}
