package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.ui.common.rememberToday
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * The calendar in the app (U21): the month of the date chosen, with the marks of what each day has, and the list of
 * the selected day from our events, the phone's calendar (when it may be read) and reminders. The kind of month
 * (Gregorian or Hebrew) is kept between visits. It opens on [start], a day the month widget was tapped on, or on
 * today. [onZmanim] opens the zmanim of the selected day, and [onSettings] what the calendar shows. It goes to the day
 * of an event that was just saved ([added]) once, so that it is seen.
 */
@Composable
fun CalendarDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    onAdd: (LocalDate) -> Unit,
    onEdit: (Long) -> Unit,
    onReminder: (Long) -> Unit,
    onZmanim: (LocalDate) -> Unit,
    onSettings: () -> Unit,
    start: LocalDate? = null,
    added: LocalDate? = null,
    onAddedShown: () -> Unit = {},
) {
    val context = LocalContext.current
    val zone = graph.clock.zone
    val today = rememberToday(graph.clock)
    val prefs = remember { CalendarPrefs.of(context) }
    val settings by graph.settings.calendar.collectAsStateWithLifecycle(initialValue = null)
    var chosen by remember { mutableStateOf<MonthBasis?>(null) }
    var anchor by rememberSaveable { mutableStateOf(start ?: today) }
    var selected by rememberSaveable { mutableStateOf(start ?: today) }
    // Who left the calendar on today finds it on today, also when that is another day by now.
    var opened by rememberSaveable { mutableStateOf(today) }
    LaunchedEffect(today) {
        if (selected == opened && today != opened) {
            selected = today
            anchor = today
        }
        opened = today
    }
    // The phone's calendar does not tell of its changes, which are made in another app: it is read again on the way
    // back from there.
    var returns by remember { mutableIntStateOf(0) }
    var away by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (away) returns++
        onPauseOrDispose { away = true }
    }
    val waiting by graph.reminders.pending.collectAsStateWithLifecycle(initialValue = emptyList())
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    val where = place ?: return
    val now = settings ?: return
    val basis = chosen.takeIf { now.dates == CalendarDates.BOTH } ?: CalendarPrefs.basis(prefs, now.dates)
    val dates = remember(where) { HebrewDates(where.inIsrael) }

    // With the months beside it, which are seen as soon as the finger turns to them.
    val page = CalendarModel.page(basis, anchor)
    val (from, until) = remember(basis, page) {
        CalendarModel.at(basis, page - 1).minusDays(WEEK) to CalendarModel.at(basis, page + 2).plusDays(WEEK)
    }
    val ours by remember(from, until) {
        graph.events.observeBetween(dayStart(from, zone), dayStart(until, zone))
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var others by remember { mutableStateOf(MonthOthers()) }
    LaunchedEffect(from, until, ours, now, waiting, returns) {
        others = withContext(Dispatchers.IO) { monthOthers(graph, from, until, zone, now) }
    }
    val byDay = remember(ours, from, until) { CalendarModel.occurrences(ours, from, until, zone) }
    // The dates of a month are worked out once, and its marks when what is on its days changes.
    val plain = remember(basis, dates) { mutableMapOf<Int, CalendarMonth>() }
    val months = remember(basis, dates, byDay, others) {
        { at: Int ->
            val month = plain.getOrPut(at) { CalendarModel.month(basis, CalendarModel.at(basis, at), dates) }
            CalendarModel.marked(month) { day -> dayMarks(day, byDay[day].orEmpty(), others) }
        }
    }
    val month = remember(months, page) { months(page) }
    var device by remember { mutableStateOf(emptyMap<LocalDate, List<DayEntry>>()) }
    LaunchedEffect(selected, now, returns) {
        // The days beside the selected one too, for the finger that turns to them.
        val days = listOf(selected, selected.plusDays(1), selected.minusDays(1))
        device = device.filterKeys { now.deviceEvents && it in days }
        if (!now.deviceEvents) return@LaunchedEffect
        days.forEach { day ->
            val entries = withContext(Dispatchers.IO) { deviceEntries(graph, day) }
            device = device + (day to entries)
        }
    }
    val entries = remember(byDay, others, device) {
        { day: LocalDate ->
            CalendarModel.sorted(
                byDay[day].orEmpty().map { CalendarModel.entry(it, zone) } +
                    device[day].orEmpty() +
                    others.reminders.filter { it.first == day }.map { it.second },
            )
        }
    }
    // It stays the same object until something in it changes, so that the month and the day's list are not composed
    // again for anything else.
    val view = remember(month, months, selected, entries, dates, now.dates) {
        CalendarView(
            month = month,
            selected = selected,
            today = today,
            entries = entries,
            dates = dates,
            shown = now.dates,
            months = months,
        )
    }
    val actions = remember(context, prefs, basis, onAdd, onEdit, onReminder, onZmanim, onSettings) {
        object : CalendarActions {
            override fun move(months: Int) {
                anchor = CalendarModel.move(basis, anchor, months)
                selected = if (today in CalendarModel.range(basis, anchor)) today else anchor
            }

            override fun today() {
                anchor = today
                selected = today
            }

            override fun basis(basis: MonthBasis) {
                CalendarPrefs.setBasis(prefs, basis)
                anchor = selected
                chosen = basis
            }

            override fun select(date: LocalDate) {
                selected = date
                if (date !in CalendarModel.range(basis, anchor)) anchor = date
            }

            override fun add() = onAdd(selected)

            override fun zmanim() = onZmanim(selected)

            override fun settings() = onSettings()

            override fun open(entry: DayEntry) {
                when (entry.source) {
                    EntrySource.OURS -> onEdit(entry.id)

                    EntrySource.REMINDER -> onReminder(entry.id)

                    EntrySource.DEVICE -> runCatching {
                        context.startActivity(
                            WidgetIntents.openCalendarEvent(context, entry.id, entry.beginMillis, entry.endMillis),
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(added) {
        if (added != null) {
            actions.select(added)
            onAddedShown()
        }
    }
    CalendarScreen(view = view, actions = actions, onBack = onBack)
}

private const val WEEK = 7L

private suspend fun deviceEntries(graph: AppGraph, day: LocalDate): List<DayEntry> {
    val calendar = graph.phoneCalendar
    if (!runCatching { calendar.canRead() }.getOrDefault(false)) return emptyList()
    return runCatching { calendar.events(day) }.getOrDefault(emptyList()).map { CalendarModel.entry(it, day) }
}
