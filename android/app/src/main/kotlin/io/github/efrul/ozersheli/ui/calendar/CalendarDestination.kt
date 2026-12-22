package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.AddBarEvent
import io.github.efrul.ozersheli.ui.common.rememberAddBar
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The calendar in the app (U21): the month of the date chosen, with the marks of what each day has, and the list of
 * the selected day from our events, the phone's calendar (when it may be read) and reminders. The kind of month
 * (Gregorian or Hebrew) is kept between visits. It opens on [start], a day the month widget was tapped on, or on
 * today. [onZmanim] opens the zmanim of the selected day.
 */
@Composable
fun CalendarDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    onAdd: (LocalDate) -> Unit,
    onEdit: (Long) -> Unit,
    onReminders: () -> Unit,
    onZmanim: (LocalDate) -> Unit,
    start: LocalDate? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val zone = graph.clock.zone
    val today = remember { LocalDate.now(graph.clock) }
    val prefs = remember { CalendarPrefs.of(context) }
    var basis by remember {
        mutableStateOf(CalendarPrefs.basis(prefs))
    }
    var anchor by rememberSaveable { mutableStateOf(start ?: today) }
    var selected by rememberSaveable { mutableStateOf(start ?: today) }
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    val where = place ?: return
    val dates = remember(where) { HebrewDates(where.inIsrael) }

    val shown = remember(basis, anchor, dates) { CalendarModel.month(basis, anchor, dates) }
    val from = shown.first
    val until = shown.last.plusDays(1)
    val ours by remember(from, until) {
        graph.events.observeBetween(dayStart(from, zone), dayStart(until, zone))
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var others by remember(from, until) { mutableStateOf(MonthOthers()) }
    LaunchedEffect(from, until, ours) {
        others = withContext(Dispatchers.IO) { monthOthers(graph, from, until, zone) }
    }
    val byDay = remember(ours, from, until) { CalendarModel.occurrences(ours, from, until, zone) }
    val month = remember(shown, byDay, others) {
        CalendarModel.marked(shown) { day -> dayMarks(day, byDay[day].orEmpty(), others) }
    }
    var device by remember(selected) { mutableStateOf(emptyList<DayEntry>()) }
    LaunchedEffect(selected) {
        device = withContext(Dispatchers.IO) { deviceEntries(graph, selected) }
    }
    // Both stay the same objects until something in them changes: every letter typed in the pill composes this again, and
    // the month and the day's list are not to be composed with it.
    val view = remember(month, selected, byDay, others, device, dates) {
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
        )
    }
    val actions = remember(context, prefs, onAdd, onEdit, onReminders, onZmanim) {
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

            override fun zmanim() = onZmanim(selected)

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
    // What is typed or said in the pill is an event on the selected day, saved at once; "עריכה" opens it.
    val edit = stringResource(R.string.calendar_edit)
    val add = rememberAddBar(graph, onTyped = { text ->
        val day = selected
        scope.launch {
            val event = QuickEvent.of(text, LocalDateTime.now(graph.clock))
            val saved = graph.events.save(event.on(day, zone))
            val time = event.time?.let { hm(it) } ?: context.getString(R.string.calendar_all_day)
            val said = context.getString(R.string.calendar_added, HebrewText.weekday(day), event.title, time)
            // By default a snackbar with a button stays until it is tapped, and this one covers the day.
            val answer = snackbar.showSnackbar(said, actionLabel = edit, duration = SnackbarDuration.Long)
            if (answer == SnackbarResult.ActionPerformed) onEdit(saved.id)
        }
    })
    val error = add.controller.ui.error?.let { addressedString(it) }
    LaunchedEffect(error) {
        if (error != null) {
            snackbar.showSnackbar(error)
            add.onEvent(AddBarEvent.ErrorShown)
        }
    }
    CalendarScreen(
        view = view,
        actions = actions,
        onBack = onBack,
        add = add.controller.ui,
        onAddEvent = add.onEvent,
        level = { add.controller.level },
        snackbar = snackbar,
    )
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
