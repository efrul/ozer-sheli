package io.github.efrul.ozersheli.ui.zmanim

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.engine.HebrewText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * The zmanim screen in the app (U23): the times of the place chosen in settings, today first, or [start], the day of the
 * calendar it was opened from; moved on every minute. A tap on a time sets a reminder by it, named after it ("שקיעה
 * בעוד 20 דקות"), and the screen shows it on that row.
 */
@Composable
fun ZmanimDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    onPlace: () -> Unit,
    onMinyanim: () -> Unit,
    start: LocalDate? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val instant by produceState(Instant.now(graph.clock)) {
        while (true) {
            value = Instant.now(graph.clock)
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
        }
    }
    val reminders by graph.reminders.pending.collectAsStateWithLifecycle(emptyList())
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    val where = place ?: return
    // The zmanim are in the place's time zone, and so are "now", "today" and the reminders set by them, also when the
    // phone is in another one (abroad, with a place in Israel).
    val zone = where.zone
    // The same object until the minute passes: the reminders are read after the times are shown, and the rows that they do
    // not change are not composed again.
    val now = remember(instant, zone) { LocalDateTime.ofInstant(instant, zone) }
    val today = now.toLocalDate()
    val dates = remember(where) { HebrewDates(where.inIsrael) }
    val candles = remember(where, today) { DayZmanim.nextCandleLighting(today.atStartOfDay(), where) }
    val tomorrow = remember(where, today) { ZmanRow.of(DayZmanim.day(today.plusDays(1), where)).firstOrNull() }
    val actions = object : ZmanimActions {
        override fun place() = onPlace()

        override fun minyanim() = onMinyanim()

        override fun remind(date: LocalDate, row: ZmanRow, minutesBefore: Int?) {
            scope.launch {
                for (old in reminders.filter { minutesBefore(context, it, row, date, zone) != null }) {
                    graph.reminderScheduler.cancel(old.id)
                    graph.reminders.delete(old.id)
                }
                if (minutesBefore != null) {
                    val at = reminderAt(date, row.time, minutesBefore, zone)
                    if (at.isAfter(Instant.now(graph.clock))) {
                        val text = reminderText(context, label(context, row), minutesBefore)
                        graph.reminderScheduler.schedule(graph.reminders.create(text, at))
                    }
                }
            }
        }
    }
    ZmanimScreen(
        start = start ?: today,
        now = now,
        day = { date ->
            val rows = remember(where, date) { ZmanRow.of(DayZmanim.day(date, where)) }
            ZmanimDay(
                place = where.name,
                date = date,
                today = today,
                hebrewDate = remember(dates, date) { dates.format(date, withYear = false) },
                rows = rows,
                holiday = remember(dates, date) { dates.holiday(date) },
                tomorrow = tomorrow,
                candles = candles,
                reminders = remember(rows, reminders, date) { remindersByRow(context, rows, reminders, date, zone) },
            )
        },
        actions = actions,
        onBack = onBack,
    )
}

/**
 * When the reminder set [minutesBefore] before a zman at [time] on [date] rings: the zman is in [placeZone], the
 * place's time zone, whatever the phone's is.
 */
internal fun reminderAt(date: LocalDate, time: LocalTime, minutesBefore: Int, placeZone: ZoneId): Instant =
    date.atTime(time).atZone(placeZone).minusMinutes(minutesBefore.toLong()).toInstant()

/** "שקיעה", "שקיעה בעוד 20 דקות" for a reminder [minutes] before it, and "20 דקות אחרי שקיעה" for one after it. */
private fun reminderText(context: Context, name: String, minutes: Int): String {
    val away = HebrewText.duration(abs(minutes) * MINUTE_MS / 1000)
    return when {
        minutes == 0 -> name
        minutes > 0 -> context.getString(R.string.zmanim_reminder_text_before, name, away)
        else -> context.getString(R.string.zmanim_reminder_text_after, name, away)
    }
}

/** "שקיעה", or "סוף זמן תפילה, גר״א" for one opinion's time. */
private fun label(context: Context, row: ZmanRow): String =
    row.by?.let { context.getString(R.string.zmanim_with_opinion, row.name, it) } ?: row.name

/** The reminders set on [rows] of [date], by the row's key, in minutes before the zman. */
private fun remindersByRow(
    context: Context,
    rows: List<ZmanRow>,
    reminders: List<Reminder>,
    date: LocalDate,
    zone: ZoneId,
): Map<String, Int> = buildMap {
    for (row in rows) {
        reminders.firstNotNullOfOrNull { minutesBefore(context, it, row, date, zone) }?.let { put(row.key, it) }
    }
}

/**
 * How long before [row] a [reminder] set here rings, or null when it is not one of its reminders: its text says how far
 * from this zman it is, and that is where it is. Reminders of earlier versions have no opinion in their text, and say
 * any time in minutes.
 */
internal fun minutesBefore(context: Context, reminder: Reminder, row: ZmanRow, date: LocalDate, zone: ZoneId): Int? {
    val away = reminderAt(date, row.time, 0, zone).toEpochMilli() - reminder.triggerAt
    if (away % MINUTE_MS != 0L) return null
    val minutes = (away / MINUTE_MS).toInt()
    val texts = listOf(label(context, row), row.name).flatMap { name ->
        val before = context.getString(R.string.zmanim_reminder_text_minutes, name, minutes)
        listOf(reminderText(context, name, minutes), before)
    }
    return minutes.takeIf { reminder.text in texts }
}

private const val MINUTE_MS = 60_000L
