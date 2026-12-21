package io.github.efrul.ozersheli.ui.calendar

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The calendar in the app (U21): the month of the date chosen, with the dots of what each day has, and the list of
 * the selected day from our events, the phone's calendar (when it may be read), reminders, holidays and Shabbat. The
 * kind of month (Gregorian or Hebrew) is kept between visits.
 */
@Composable
fun CalendarDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    onAdd: (LocalDate) -> Unit,
    onEdit: (Long) -> Unit,
    onReminders: () -> Unit,
) {
    val context = LocalContext.current
    val zone = graph.clock.zone
    val today = remember { LocalDate.now(graph.clock) }
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var basis by remember {
        mutableStateOf(MonthBasis.valueOf(prefs.getString(BASIS, null) ?: MonthBasis.GREGORIAN.name))
    }
    var anchor by rememberSaveable { mutableStateOf(today) }
    var selected by rememberSaveable { mutableStateOf(today) }
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    val where = place ?: return
    val dates = remember(where) { HebrewDates(where.inIsrael) }

    val shown = remember(basis, anchor, dates) { CalendarModel.month(basis, anchor, dates) }
    val from = shown.first
    val until = shown.last.plusDays(1)
    val ours by remember(from, until) {
        graph.events.observeBetween(start(from, zone), start(until, zone))
    }.collectAsState(initial = emptyList())
    var others by remember(from, until) { mutableStateOf(MonthOthers()) }
    LaunchedEffect(from, until, ours) {
        others = withContext(Dispatchers.IO) { others(graph, from, until, zone) }
    }
    val byDay = remember(ours, from, until) { CalendarModel.occurrences(ours, from, until, zone) }
    val month = remember(shown, byDay, others) {
        CalendarModel.month(basis, anchor, dates) { day -> marks(day, byDay[day].orEmpty(), others, dates) }
    }
    var device by remember(selected) { mutableStateOf(emptyList<DayEntry>()) }
    LaunchedEffect(selected) {
        device = withContext(Dispatchers.IO) { deviceEntries(graph, selected) }
    }
    val entries = CalendarModel.sorted(
        byDay[selected].orEmpty().map { CalendarModel.entry(it, zone) } +
            device +
            others.reminders.filter { it.first == selected }.map { it.second } +
            hebrewEntries(context, selected, dates, where, zone),
    )
    val view = CalendarView(
        month = month,
        selected = selected,
        selectedHebrew = dates.format(selected, withYear = true),
        today = today,
        entries = entries,
    )
    val actions = object : CalendarActions {
        override fun move(months: Int) {
            anchor = CalendarModel.move(basis, anchor, months)
            selected = if (today in CalendarModel.range(basis, anchor)) today else anchor
        }

        override fun today() {
            anchor = today
            selected = today
        }

        override fun basis(basis: MonthBasis) {
            prefs.edit().putString(BASIS, basis.name).apply()
            anchor = selected
            setBasis(basis)
        }

        private fun setBasis(value: MonthBasis) {
            basis = value
        }

        override fun select(date: LocalDate) {
            selected = date
            if (date !in CalendarModel.range(basis, anchor)) anchor = date
        }

        override fun add() = onAdd(selected)

        override fun open(entry: DayEntry) {
            when (entry.source) {
                EntrySource.OURS -> onEdit(entry.id)

                EntrySource.REMINDER -> onReminders()

                EntrySource.DEVICE -> runCatching {
                    context.startActivity(
                        WidgetIntents.openCalendarEvent(context, entry.id, entry.beginMillis, entry.endMillis),
                    )
                }

                EntrySource.HOLIDAY, EntrySource.SHABBAT -> Unit
            }
        }
    }
    CalendarScreen(view = view, actions = actions, onBack = onBack)
}

/** What the month has besides our events: the days with phone events, and the reminders, by day. */
private data class MonthOthers(
    val deviceDays: Set<LocalDate> = emptySet(),
    val reminders: List<Pair<LocalDate, DayEntry>> = emptyList(),
)

private suspend fun others(graph: AppGraph, from: LocalDate, until: LocalDate, zone: ZoneId): MonthOthers {
    val calendar = graph.calendar
    val deviceDays = if (runCatching { calendar.canRead() }.getOrDefault(false)) {
        val days = mutableSetOf<LocalDate>()
        var day = from
        while (day.isBefore(until)) {
            if (runCatching { calendar.events(day).isNotEmpty() }.getOrDefault(false)) days += day
            day = day.plusDays(1)
        }
        days
    } else {
        emptySet()
    }
    val reminders = graph.reminders.between(start(from, zone), start(until, zone)).filter { !it.done }.map {
        val at = Instant.ofEpochMilli(it.triggerAt).atZone(zone)
        at.toLocalDate() to
            DayEntry(title = it.text, source = EntrySource.REMINDER, time = at.toLocalTime(), id = it.id)
    }
    return MonthOthers(deviceDays, reminders)
}

private suspend fun deviceEntries(graph: AppGraph, day: LocalDate): List<DayEntry> {
    val calendar = graph.calendar
    if (!runCatching { calendar.canRead() }.getOrDefault(false)) return emptyList()
    return runCatching { calendar.events(day) }.getOrDefault(emptyList()).map {
        DayEntry(
            title = it.title,
            source = EntrySource.DEVICE,
            time = it.start.toLocalTime().takeIf { _ -> !it.allDay && it.start.toLocalDate() == day },
            until = it.end?.toLocalTime()?.takeIf { _ -> !it.allDay && it.end.toLocalDate() == day },
            id = it.eventId,
            beginMillis = it.beginMillis,
            endMillis = it.endMillis,
        )
    }
}

/** The holiday or fast of [day], candle lighting on its eve, and the end of Shabbat or a holiday. */
private fun hebrewEntries(
    context: Context,
    day: LocalDate,
    dates: HebrewDates,
    place: ZmanimPlace,
    zone: ZoneId,
): List<DayEntry> {
    val holiday = dates.holiday(day)?.let { DayEntry(title = it, source = EntrySource.HOLIDAY, hebrew = true) }
    val candles = DayZmanim.candleLighting(day, place)?.let {
        DayEntry(
            title = context.getString(R.string.calendar_candles),
            source = EntrySource.SHABBAT,
            time = CalendarModel.localTime(day, it, place.zone, zone),
            hebrew = true,
        )
    }
    val havdalah = DayZmanim.havdalahOn(day, place)?.let {
        DayEntry(
            title = it.name,
            source = EntrySource.SHABBAT,
            time = CalendarModel.localTime(day, it.at.toLocalTime(), place.zone, zone),
            hebrew = true,
        )
    }
    return listOfNotNull(holiday, candles, havdalah)
}

private fun marks(day: LocalDate, ours: List<CalendarEvent>, others: MonthOthers, dates: HebrewDates): List<DayMark> =
    ours.map { if (it.dateBasis == CalendarEvent.BASIS_HEBREW) DayMark.HEBREW else DayMark.EVENT } +
        listOfNotNull(
            DayMark.EVENT.takeIf { day in others.deviceDays },
            DayMark.EVENT.takeIf { others.reminders.any { it.first == day } },
            DayMark.HEBREW.takeIf { dates.holiday(day) != null },
        )

private fun start(day: LocalDate, zone: ZoneId): Instant = day.atStartOfDay(zone).toInstant()

private const val PREFS = "calendar"
private const val BASIS = "month_basis"
