package io.github.efrul.ozersheli.ui.zmanim

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DayTime
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.Reminder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * The zmanim screen in the app (U23): the times of the place chosen in settings, today first, moved on every minute.
 * A bell sets a reminder by a zman, named after it ("שקיעה בעוד 20 דקות"), and the screen shows it on that zman's row.
 */
@Composable
fun ZmanimDestination(graph: AppGraph, onBack: () -> Unit, onPlace: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val instant by produceState(Instant.now(graph.clock)) {
        while (true) {
            value = Instant.now(graph.clock)
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
        }
    }
    var offset by rememberSaveable { mutableLongStateOf(0L) }
    var changed by remember { mutableIntStateOf(0) }
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    val where = place ?: return
    // The zmanim are in the place's time zone, and so are "now", "today" and the reminders set by them, also when the
    // phone is in another one (abroad, with a place in Israel).
    val zone = where.zone
    val now = LocalDateTime.ofInstant(instant, zone)
    val today = now.toLocalDate()
    val date = today.plusDays(offset)
    val times = remember(where, date) { DayZmanim.day(date, where) }
    var reminders by remember(date, where) { mutableStateOf(emptyList<Reminder>()) }
    LaunchedEffect(date, where, changed) {
        val from = date.atStartOfDay(zone).toInstant()
        reminders = graph.reminders.between(from, from.plus(Duration.ofDays(1))).filter { !it.done }
    }
    val day = ZmanimDay(
        place = where.name,
        date = date,
        today = today,
        hebrewDate = remember(where, date) { HebrewDates(where.inIsrael).format(date, withYear = true) },
        times = times,
        candles = remember(where, today) { DayZmanim.nextCandleLighting(today.atStartOfDay(), where) },
        reminders = remindersByZman(context, times, reminders, date, zone),
    )
    val actions = object : ZmanimActions {
        override fun day(days: Long) {
            offset += days
        }

        override fun place() = onPlace()

        override fun remind(time: DayTime, minutesBefore: Int?) {
            scope.launch {
                for (old in reminders.filter { matches(context, it, time, date, zone) }) {
                    graph.reminderScheduler.cancel(old.id)
                    graph.reminders.delete(old.id)
                }
                if (minutesBefore != null) {
                    val at = reminderAt(date, time.first, minutesBefore, zone)
                    if (at.isAfter(Instant.now(graph.clock))) {
                        val text = reminderText(context, time.name, minutesBefore)
                        graph.reminderScheduler.schedule(graph.reminders.create(text, at))
                    }
                }
                changed++
            }
        }
    }
    ZmanimScreen(day = day, now = now, actions = actions, onBack = onBack)
}

/**
 * When the bell's reminder [minutesBefore] before a zman at [time] on [date] rings: the zman is in [placeZone], the
 * place's time zone, whatever the phone's is.
 */
internal fun reminderAt(date: LocalDate, time: LocalTime, minutesBefore: Int, placeZone: ZoneId): Instant =
    date.atTime(time).minusMinutes(minutesBefore.toLong()).atZone(placeZone).toInstant()

/** "שקיעה", or "שקיעה בעוד 20 דקות" for a reminder [minutes] before it. */
private fun reminderText(context: Context, name: String, minutes: Int): String =
    if (minutes == 0) name else context.getString(R.string.zmanim_reminder_text_before, name, minutes)

/** The reminders the bell set on [times] of [date], by zman id, in minutes before the zman. */
private fun remindersByZman(
    context: Context,
    times: List<DayTime>,
    reminders: List<Reminder>,
    date: LocalDate,
    zone: ZoneId,
): Map<String, Int> {
    val found = mutableMapOf<String, Int>()
    for (time in times) {
        val reminder = reminders.firstOrNull { matches(context, it, time, date, zone) } ?: continue
        val at = date.atTime(time.first).atZone(zone).toInstant().toEpochMilli()
        found[time.id] = ((at - reminder.triggerAt) / MINUTE_MS).toInt()
    }
    return found
}

/** Whether [reminder] is one the bell set on [time]: with its text, and up to an hour before it. */
private fun matches(context: Context, reminder: Reminder, time: DayTime, date: LocalDate, zone: ZoneId): Boolean {
    if (REMIND_BEFORE.none { reminder.text == reminderText(context, time.name, it) }) return false
    val at = date.atTime(time.first).atZone(zone).toInstant().toEpochMilli()
    return reminder.triggerAt in (at - HOUR_MS)..at
}

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
