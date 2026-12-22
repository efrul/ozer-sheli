package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** A new event of our calendar on [date], or the event [id] to change or delete (U22). */
@Composable
fun EventDestination(graph: AppGraph, id: Long, date: LocalDate?, onClose: () -> Unit) {
    val zone = graph.clock.zone
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now(graph.clock) }
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    var draft by remember { mutableStateOf<EventDraft?>(null) }
    var stored by remember { mutableStateOf<CalendarEvent?>(null) }
    val settings by graph.settings.calendar.collectAsState(CalendarSettings())
    LaunchedEffect(id) {
        if (id == 0L) {
            draft = newEvent(date ?: today, graph.settings.calendar.first(), EVENING)
        } else {
            val event = graph.events.get(id)
            if (event == null) {
                onClose()
            } else {
                stored = event
                draft = draftOf(event, zone)
            }
        }
    }
    val where = place ?: return
    val current = draft ?: return
    val context = EventContext(
        today = today,
        sunset = remember(where, current.date) {
            DayZmanim.sunset(current.date, where)?.let { CalendarModel.localTime(current.date, it, where.zone, zone) }
        },
        dates = remember(where) { HebrewDates(where.inIsrael) },
        usual = settings.alert,
    )
    EventScreen(
        draft = current,
        context = context,
        onChange = { draft = it },
        onSave = { saved ->
            scope.launch {
                graph.events.save(eventOf(saved, stored, zone))
                graph.eventAlerts.reschedule()
                onClose()
            }
        },
        onDelete = stored?.let { event ->
            {
                scope.launch {
                    graph.events.delete(event.id)
                    graph.eventAlerts.reschedule()
                    onClose()
                }
            }
        },
        onClose = onClose,
    )
}

/** The hour a new event starts at until another is chosen. */
private val EVENING = LocalTime.of(19, 0)
