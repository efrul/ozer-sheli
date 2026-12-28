package io.github.efrul.ozersheli.assist

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen
import java.time.LocalDate
import java.time.LocalTime

/** Where something of today stands: behind, on now, the next to come, or a reminder that waits since its hour. */
enum class AgendaState { OVER, NOW, NEXT, LATE }

/** An event or a reminder; [away] is in how long the next one comes ("בעוד 40 דקות"), when that is soon. */
@Immutable
data class AgendaItem(val entry: DayEntry, val state: AgendaState? = null, val away: String? = null)

/** A day with what is on it: [label] is "מחר" or its weekday, and [number] and [month] are its leaf of the calendar. */
@Immutable
data class AgendaDay(
    val date: LocalDate,
    val label: String,
    val weekday: String,
    val number: String,
    val month: String,
    val hebrew: String? = null,
    val civil: String? = null,
    val holiday: String? = null,
    val items: List<AgendaItem> = emptyList(),
)

/**
 * What there is on a day or on several, as `calendar.events` and `reminders.list` found it (docs/design/screens.md §18).
 * [told] is how it is said, which the cards show instead. [onlyReminders]: nothing else was asked about. [connect]: the
 * phone's own calendar could be shown too, when the user lets it.
 */
@Immutable
data class AgendaAnswer(
    val days: List<AgendaDay>,
    val told: String = "",
    val onlyReminders: Boolean = false,
    val connect: Boolean = false,
) {
    /** A day with nothing on it: the answer's words say so. */
    val isEmpty: Boolean get() = days.all { it.items.isEmpty() }

    companion object {
        /** From what the tool found (`ResultCard.data`); null when it is not an agenda. */
        fun of(data: Map<String, Any?>): AgendaAnswer? {
            if ("days" !in data || "items" !in data) return null
            val items = data.objects("items").mapNotNull { item ->
                val date = item.date("date") ?: return@mapNotNull null
                date to AgendaItem(
                    entry = entry(item) ?: return@mapNotNull null,
                    state = AgendaState.entries.firstOrNull { it.name.equals(item.text("state"), ignoreCase = true) },
                    away = item.text("away"),
                )
            }.groupBy({ (date, _) -> date }, { (_, item) -> item })
            val days = data.objects("days").mapNotNull { day ->
                val date = day.date("date") ?: return@mapNotNull null
                AgendaDay(
                    date = date,
                    label = day.text("label").orEmpty(),
                    weekday = day.text("weekday").orEmpty(),
                    number = day.text("number").orEmpty(),
                    month = day.text("month").orEmpty(),
                    hebrew = day.text("hebrew"),
                    civil = day.text("civil"),
                    holiday = day.text("holiday"),
                    items = items[date].orEmpty(),
                )
            }
            // Nothing in a whole week has no day to show, and the words say it.
            if (days.isEmpty()) return null
            return AgendaAnswer(
                days = days,
                // "מחר פנוי עד 10:00" is not on the cards.
                told = if (data["free"] == true) "" else data.text("text") ?: data.text("summary").orEmpty(),
                onlyReminders = data["only"] == "reminders",
                connect = data["connect"] == true,
            )
        }

        private fun entry(item: Map<*, *>): DayEntry? = DayEntry(
            title = item.text("title") ?: return null,
            source = when (item.text("kind")) {
                "event" -> EntrySource.OURS
                "phone" -> EntrySource.DEVICE
                "reminder" -> EntrySource.REMINDER
                else -> return null
            },
            time = item.time("time"),
            until = item.time("end"),
            repeat = item.text("repeat")?.uppercase(),
            id = item.long("id"),
            beginMillis = item.long("epochMillis"),
            endMillis = item.long("endMillis"),
            place = item.text("location"),
            goesOn = item["goesOn"] == true,
            endsLater = item["endsLater"] == true,
        )

        private fun Map<*, *>.date(key: String) = text(key)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

        private fun Map<*, *>.time(key: String) = text(key)?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

        private fun Map<*, *>.long(key: String): Long = (this[key] as? Number)?.toLong() ?: 0L
    }
}

/**
 * Where a tap on an agenda leads: chip keys that open the thing itself ([openIntent]) and not a request, so that what is
 * opened is exactly what was tapped.
 */
object AgendaKeys {
    private const val EVENT = ChipKeys.OPEN + "event:"
    private const val PHONE_EVENT = ChipKeys.OPEN + "phone:"
    private const val REMINDER = ChipKeys.OPEN + "reminder:"
    private const val DAY = ChipKeys.OPEN + "day:"
    private const val NEW_EVENT = ChipKeys.OPEN + "new_event:"
    private const val NEW_REMINDER = ChipKeys.OPEN + "new_reminder:"

    /** The settings of the calendar, where the phone's own is connected. */
    const val CONNECT = ChipKeys.OPEN + "calendar_settings"

    /** Our event in its editor, a reminder in its own, and an event of the phone's calendar in the calendar app. */
    fun entry(entry: DayEntry, date: LocalDate): String = when (entry.source) {
        EntrySource.OURS -> EVENT + entry.id
        EntrySource.DEVICE -> "$PHONE_EVENT${entry.id}:${entry.beginMillis}:${entry.endMillis}:$date"
        EntrySource.REMINDER -> REMINDER + entry.id
    }

    /** The calendar on [date]. */
    fun day(date: LocalDate): String = DAY + date

    fun newEvent(date: LocalDate): String = NEW_EVENT + date

    fun newReminder(date: LocalDate): String = NEW_REMINDER + date

    /** What [key] opens: a screen of the app, or an event in the calendar app. Null for any other key. */
    fun intent(context: Context, key: String): Intent? = when {
        key.startsWith(EVENT) -> key.removePrefix(EVENT).toLongOrNull()?.let { id ->
            screen(context, MainActivity.ACTION_OPEN_CALENDAR).putExtra(WidgetIntents.EXTRA_EVENT_ID, id)
        }

        key.startsWith(PHONE_EVENT) -> phoneEvent(context, key.removePrefix(PHONE_EVENT).split(':'))

        key.startsWith(REMINDER) -> key.removePrefix(REMINDER).toLongOrNull()?.let { id ->
            screen(context, MainActivity.ACTION_OPEN_REMINDERS).putExtra(WidgetIntents.EXTRA_REMINDER_ID, id)
        }

        key.startsWith(DAY) -> screen(context, MainActivity.ACTION_OPEN_CALENDAR)
            .putExtra(WidgetIntents.EXTRA_DATE, key.removePrefix(DAY))

        key.startsWith(NEW_EVENT) -> screen(context, MainActivity.ACTION_OPEN_CALENDAR)
            .putExtra(WidgetIntents.EXTRA_DATE, key.removePrefix(NEW_EVENT))
            .putExtra(WidgetIntents.EXTRA_CREATE, true)

        key.startsWith(NEW_REMINDER) -> screen(context, MainActivity.ACTION_OPEN_REMINDERS)
            .putExtra(WidgetIntents.EXTRA_DATE, key.removePrefix(NEW_REMINDER))
            .putExtra(WidgetIntents.EXTRA_CREATE, true)

        key == CONNECT -> screen(context, MainActivity.ACTION_OPEN_SETTINGS)
            .putExtra(MainActivity.EXTRA_TOPIC, SettingsTopic.CALENDAR.name)

        else -> null
    }

    /** The event in the calendar app, or its day in our calendar when the phone has no such app. */
    private fun phoneEvent(context: Context, parts: List<String>): Intent? {
        if (parts.size != PHONE_EVENT_PARTS) return null
        val (id, begin, end) = parts.map { it.toLongOrNull() ?: 0L }
        return WidgetIntents.openCalendarEvent(context, id, begin, end).takeIf { it.action == Intent.ACTION_VIEW }
            ?: intent(context, DAY + parts.last())
    }

    private fun screen(context: Context, action: String): Intent = Intent(context, MainActivity::class.java)
        .setAction(action)
        .toScreen()

    private const val PHONE_EVENT_PARTS = 4
}
