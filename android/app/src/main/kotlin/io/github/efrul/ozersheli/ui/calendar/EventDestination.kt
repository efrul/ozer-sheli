package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.EventRepeat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A new event of our calendar on [date], or the event [id] to change or delete (U22). */
@Composable
fun EventDestination(graph: AppGraph, id: Long, date: LocalDate?, onClose: () -> Unit) {
    val zone = graph.clock.zone
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now(graph.clock) }
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    var draft by remember { mutableStateOf<EventDraft?>(null) }
    var stored by remember { mutableStateOf<CalendarEvent?>(null) }
    LaunchedEffect(id) {
        if (id == 0L) {
            draft = EventDraft(date = date ?: today, hebrew = graph.settings.calendar.first().pickHebrew)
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
    )
    EventScreen(
        draft = current,
        context = context,
        onChange = { draft = it },
        onSave = { saved ->
            scope.launch {
                graph.events.save(eventOf(saved, stored, zone))
                onClose()
            }
        },
        onDelete = stored?.let { event ->
            {
                scope.launch {
                    graph.events.delete(event.id)
                    onClose()
                }
            }
        },
        onClose = onClose,
    )
}

internal fun draftOf(event: CalendarEvent, zone: ZoneId): EventDraft {
    val start = Instant.ofEpochMilli(event.startAt).atZone(zone)
    return EventDraft(
        id = event.id,
        title = event.title,
        hebrew = event.dateBasis == CalendarEvent.BASIS_HEBREW,
        date = start.toLocalDate(),
        allDay = event.allDay,
        start = start.toLocalTime(),
        end = event.endAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() },
        repeat = event.repeat.name,
        rule = event.hebrewRule,
        savedDate = start.toLocalDate(),
    )
}

/** The event to store for [draft]: a Hebrew one keeps its Hebrew date (ADR-0020). */
internal fun eventOf(draft: EventDraft, stored: CalendarEvent?, zone: ZoneId): CalendarEvent {
    val start = draft.date.atTime(if (draft.allDay) java.time.LocalTime.MIDNIGHT else draft.start).atZone(zone)
    val end = draft.end?.takeIf { !draft.allDay }?.let { time ->
        // An end before the start is on the next day.
        val day = if (time.isAfter(draft.start)) draft.date else draft.date.plusDays(1)
        day.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }
    val hebrew = if (draft.hebrew || draft.repeat == EventRepeat.HEBREW_YEARLY.name) {
        HebrewDateParts.of(draft.date)
    } else {
        null
    }
    val base = stored ?: CalendarEvent(title = draft.title, startAt = 0, createdAt = 0, updatedAt = 0)
    return base.copy(
        title = draft.title.trim(),
        startAt = start.toInstant().toEpochMilli(),
        endAt = end,
        allDay = draft.allDay,
        repeat = EventRepeat.valueOf(draft.repeat),
        dateBasis = if (draft.hebrew) CalendarEvent.BASIS_HEBREW else CalendarEvent.BASIS_GREGORIAN,
        hebrewDay = hebrew?.day,
        hebrewMonth = hebrew?.month,
        hebrewYear = hebrew?.year,
        hebrewRule = draft.rule,
    )
}
