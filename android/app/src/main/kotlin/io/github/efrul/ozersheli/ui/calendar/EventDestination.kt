package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.rememberFreeLine
import io.github.efrul.ozersheli.ui.common.rememberToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * A new event of our calendar on [date], or the event [id] to change or delete (U22). [onSaved] gets the day of the one
 * that was saved, and closes the screen like [onClose].
 */
@Composable
fun EventDestination(
    graph: AppGraph,
    id: Long,
    date: LocalDate?,
    onClose: () -> Unit,
    onSaved: (LocalDate) -> Unit = { onClose() },
) {
    val zone = graph.clock.zone
    val scope = rememberCoroutineScope()
    val today = rememberToday(graph.clock)
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    // Neither what was written nor what it started from is lost when the screen is turned over.
    var writing by rememberSaveable(stateSaver = EventWriting.Saver) { mutableStateOf<EventWriting?>(null) }
    var opened by rememberSaveable { mutableStateOf<EventDraft?>(null) }
    val messages = LocalMessages.current
    val resources = LocalResources.current
    var stored by remember { mutableStateOf<CalendarEvent?>(null) }
    var saving by remember { mutableStateOf(false) }
    val settings by graph.settings.calendar.collectAsState(CalendarSettings())
    LaunchedEffect(id) {
        if (id == 0L) {
            if (writing != null) return@LaunchedEffect
            val now = graph.settings.calendar.first()
            val new = newEvent(date ?: today, now, EVENING)
            opened = new
            writing = EventWriting(new, usual = now.alert)
        } else {
            val event = graph.events.get(id)
            if (event == null) {
                onClose()
            } else {
                stored = event
                if (writing != null) return@LaunchedEffect
                val draft = draftOf(event, zone)
                opened = draft
                writing = EventWriting(draft)
            }
        }
    }
    val line = rememberFreeLine(
        written = writing?.draft?.title.orEmpty(),
        free = id == 0L,
        now = { LocalDateTime.now(graph.clock) },
        onWritten = { text -> writing = writing?.let { it.copy(draft = it.draft.copy(title = text)) } },
    )
    val where = place ?: return
    val event = writing?.copy(said = line.said) ?: return
    val current = event.shown.copy(title = line.text)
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
        onChange = { writing = event.changed(it) },
        onSave = { saved ->
            // The screen is still there until it was saved, and while it fades: a second tap would save another.
            if (!saving) {
                saving = true
                scope.launch {
                    graph.events.save(eventOf(saved.copy(title = line.nameIn(saved.title)), stored, zone))
                    graph.eventAlerts.reschedule()
                    onSaved(saved.date)
                }
            }
        },
        onDelete = stored?.let { event ->
            {
                // Not in the screen's own scope: "ביטול" is there after it was left.
                graph.appScope.launch(Dispatchers.Main) {
                    graph.events.delete(event.id)
                    graph.eventAlerts.reschedule()
                    onClose()
                    messages?.show(
                        resources.getString(R.string.event_deleted_said, event.title),
                        resources.getString(R.string.action_undo),
                    ) {
                        graph.appScope.launch {
                            graph.events.restore(event)
                            graph.eventAlerts.reschedule()
                        }
                    }
                }
            }
        },
        onClose = onClose,
        changed = opened?.let(current::changedFrom) == true,
        line = line,
    )
}

/** The hour a new event starts at until another is chosen. */
private val EVENING = LocalTime.of(19, 0)
