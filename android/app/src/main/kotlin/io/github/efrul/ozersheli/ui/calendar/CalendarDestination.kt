package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.prefs.CalendarDates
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
    onReminders: () -> Unit,
    onZmanim: (LocalDate) -> Unit,
    onSettings: () -> Unit,
    start: LocalDate? = null,
    added: LocalDate? = null,
    onAddedShown: () -> Unit = {},
) {
    val context = LocalContext.current
    val zone = graph.clock.zone
    val today = remember { LocalDate.now(graph.clock) }
    val prefs = remember { CalendarPrefs.of(context) }
    val settings by graph.settings.calendar.collectAsStateWithLifecycle(initialValue = null)
    var chosen by remember { mutableStateOf<MonthBasis?>(null) }
    var anchor by rememberSaveable { mutableStateOf(start ?: today) }
    var selected by rememberSaveable { mutableStateOf(start ?: today) }
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    val where = place ?: return
    val now = settings ?: return
    val basis = chosen.takeIf { now.dates == CalendarDates.BOTH } ?: CalendarPrefs.basis(prefs, now.dates)
    val dates = remember(where) { HebrewDates(where.inIsrael) }

    val shown = remember(basis, anchor, dates) { CalendarModel.month(basis, anchor, dates) }
    val from = shown.first
    val until = shown.last.plusDays(1)
    val ours by remember(from, until) {
        graph.events.observeBetween(dayStart(from, zone), dayStart(until, zone))
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var others by remember(from, until) { mutableStateOf(MonthOthers()) }
    LaunchedEffect(from, until, ours, now) {
        others = withContext(Dispatchers.IO) { monthOthers(graph, from, until, zone, now) }
    }
    val byDay = remember(ours, from, until) { CalendarModel.occurrences(ours, from, until, zone) }
    val month = remember(shown, byDay, others) {
        CalendarModel.marked(shown) { day -> dayMarks(day, byDay[day].orEmpty(), others) }
    }
    var device by remember(selected) { mutableStateOf(emptyList<DayEntry>()) }
    LaunchedEffect(selected, now) {
        device = if (now.deviceEvents) withContext(Dispatchers.IO) { deviceEntries(graph, selected) } else emptyList()
    }
    // Both stay the same objects until something in them changes, so that the month and the day's list are not composed
    // again for anything else.
    val view = remember(month, selected, byDay, others, device, dates, now.dates) {
        val entries = CalendarModel.sorted(
            byDay[selected].orEmpty().map { CalendarModel.entry(it, zone) } +
                device +
                others.reminders.filter { it.first == selected }.map { it.second },
        )
        CalendarView(
            month = month,
            selected = selected,
            selectedHebrew = dates.format(selected, withYear = false),
            today = today,
            entries = entries,
            holiday = dates.holiday(selected),
            dates = dates,
            shown = now.dates,
        )
    }
    val actions = remember(context, prefs, basis, onAdd, onEdit, onReminders, onZmanim, onSettings) {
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

                    EntrySource.REMINDER -> onReminders()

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

private suspend fun deviceEntries(graph: AppGraph, day: LocalDate): List<DayEntry> {
    val calendar = graph.phoneCalendar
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
