package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.MonthDays
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.EventRepeat
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.ui.common.DAY_MORNING
import java.io.Serializable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * An event being written. [date] is its (first) Gregorian day whichever calendar it is chosen by ([hebrew]); the
 * Hebrew date comes from it. [repeat] is an `EventRepeat` name and [rule] the answer to the question on a date not
 * every year has (`HebrewDateRule`).
 */
data class EventDraft(
    val id: Long = 0,
    val title: String = "",
    val hebrew: Boolean = true,
    val date: LocalDate,
    val allDay: Boolean = false,
    val start: LocalTime = LocalTime.of(19, 0),
    val end: LocalTime? = null,
    val repeat: String = "NONE",
    val rule: String? = null,
    val savedDate: LocalDate? = null,
    /** When its alerts come, in minutes before it (before its midnight, for the whole day), the earliest first. */
    val alerts: List<Int> = emptyList(),
    /** How they come; null for what the settings say. */
    val alertStyle: AlertStyle? = null,
    val place: String = "",
    val note: String = "",
) : Serializable {
    /** Whether leaving it would lose something: a new event that nothing was written in is not worth asking about. */
    fun changedFrom(opened: EventDraft): Boolean =
        if (id == 0L) listOf(title, place, note).any { it.isNotBlank() } else this != opened
}

/** A new event on [date], at [time] or for the whole day, with what the settings of the calendar give one. */
internal fun newEvent(date: LocalDate, settings: CalendarSettings, time: LocalTime? = null): EventDraft {
    val draft = EventDraft(hebrew = settings.pickHebrew, date = date, allDay = time == null)
    return draft.copy(start = time ?: draft.start, alerts = usualAlerts(settings.alert, allDay = time == null))
}

/** The alert an event gets by itself: the [usual] one of the settings, or the morning of the day it is for. */
internal fun usualAlerts(usual: Int?, allDay: Boolean): List<Int> = when {
    usual == null -> emptyList()
    allDay -> listOf(DAY_MORNING)
    else -> listOf(usual)
}

/** The draft for the whole day, or with hours: an alert it has moves to one that fits, and none stays none. */
internal fun forWholeDay(draft: EventDraft, allDay: Boolean, usual: Int?): EventDraft = draft.copy(
    allDay = allDay,
    alerts = if (draft.alerts.isEmpty()) {
        emptyList()
    } else {
        usualAlerts(usual ?: CalendarSettings.DEFAULT_ALERT, allDay)
    },
)

/** The alerts with [picked] in place of [old]: null adds one as [old], and removes the old one as [picked]. */
internal fun List<Int>.withAlert(old: Int?, picked: Int?): List<Int> =
    (filter { it != old } + listOfNotNull(picked)).distinct().sortedDescending()

/** The draft from another hour: its end moves with it, so that it stays as long as it was. */
internal fun startingAt(draft: EventDraft, start: LocalTime): EventDraft = draft.copy(
    start = start,
    end = draft.end?.plus(Duration.between(draft.start, start)),
)

/** The draft by the other calendar: an event by a Hebrew date repeats by it, and one by a Gregorian date by that. */
internal fun withBasis(draft: EventDraft, hebrew: Boolean): EventDraft = draft.copy(
    hebrew = hebrew,
    repeat = when {
        hebrew && draft.repeat == "YEARLY" -> "HEBREW_YEARLY"
        !hebrew && draft.repeat == "HEBREW_YEARLY" -> "YEARLY"
        else -> draft.repeat
    },
)

/** The draft on a day its repeat has: "בסוף כל חודש" is on the last day of the month of its date. */
internal fun onMonthEnd(draft: EventDraft): EventDraft =
    if (draft.repeat == MonthDays.MONTH_END || draft.repeat == MonthDays.HEBREW_MONTH_END) {
        draft.copy(date = MonthDays.next(draft.repeat, draft.date) ?: draft.date)
    } else {
        draft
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
        alerts = event.alerts,
        alertStyle = event.alertStyle,
        place = event.location.orEmpty(),
        note = event.note.orEmpty(),
    )
}

/** The event to store for [draft]: a Hebrew one keeps its Hebrew date (ADR-0020). */
internal fun eventOf(draft: EventDraft, stored: CalendarEvent?, zone: ZoneId): CalendarEvent {
    val start = draft.date.atTime(if (draft.allDay) LocalTime.MIDNIGHT else draft.start).atZone(zone)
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
        reminders = draft.alerts.joinToString(",").ifEmpty { null },
        alertStyle = draft.alertStyle,
        location = draft.place.trim().ifEmpty { null },
        note = draft.note.trim().ifEmpty { null },
    )
}
