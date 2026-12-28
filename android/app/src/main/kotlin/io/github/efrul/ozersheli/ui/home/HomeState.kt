package io.github.efrul.ozersheli.ui.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.platform.BatteryStatus
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.about.Change
import io.github.efrul.ozersheli.ui.automations.AutomationCard
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import io.github.efrul.ozersheli.builtins.HebrewDates as CoreHebrewDates

/** What a row of "הבא בתור" is: a reminder, a repeating one, the clock app's next alarm, or a calendar event. */
enum class UpcomingKind { REMINDER, REPEATING, ALARM, EVENT }

/**
 * A row of "הבא בתור" (docs/design/screens.md §1): the [time] in large type with its [day] under it ("היום", "מחר"),
 * the text, and what it is ([kind]: "תזכורת", "תזכורת חוזרת", "שעון מעורר", "יומן"). An event that starts within the
 * hour says in how many minutes ([minutesAway]: "יומן · בעוד 19 דק׳"), and [event] opens it in the calendar app. A
 * reminder has the time it is set to ([at], epoch ms), which is what "done" marks.
 */
@Immutable
data class UpcomingItem(
    val id: Long,
    val time: String,
    val day: String,
    val text: String,
    val kind: UpcomingKind,
    val overdue: Boolean,
    val minutesAway: Long? = null,
    val event: CalendarEventRef? = null,
    val at: Long? = null,
) {
    val repeating: Boolean get() = kind == UpcomingKind.REPEATING
}

/**
 * A calendar event's occurrence, to open it: its id, and when it begins and ends (epoch ms). One of our own calendar
 * ([own]) opens here, and the others in the phone's calendar app.
 */
@Immutable
data class CalendarEventRef(val id: Long, val begin: Long, val end: Long, val own: Boolean = false)

/**
 * The header's zmanim chip (docs/design/screens.md §1): "שקיעה 16:38", or candle lighting "שישי 16:05". A tap opens
 * today's zmanim (§15), also when the time it shows is of another day.
 */
@Immutable
data class ZmanChip(val text: String, val candles: Boolean) {
    companion object {
        /**
         * The chip for [choice]: the next zman of [day] ("שקיעה 16:38"; after its last, tomorrow's first from
         * [tomorrow]: "עלות השחר מחר 05:17"), the coming candle lighting ("שישי 16:05"), or nothing.
         */
        fun of(
            choice: HomeZmanChip,
            day: HebrewDayInfo,
            now: LocalDateTime,
            words: HebrewDates.DayWords,
            tomorrow: () -> HebrewDayInfo?,
        ): ZmanChip? {
            fun dayOf(at: LocalDateTime) =
                HebrewDates.dayWord(at.toLocalDate(), now.toLocalDate(), words).removePrefix(WEEKDAY_PREFIX)
            return when (choice) {
                HomeZmanChip.OFF -> null

                HomeZmanChip.CANDLES -> day.candleLighting?.let { at ->
                    val text = "${dayOf(at)} ${HebrewDates.time(at.toLocalTime())}"
                    ZmanChip(text, candles = true)
                }

                HomeZmanChip.NEXT -> (day.nextZman ?: tomorrow()?.nextZman)?.let { zman ->
                    val time = HebrewDates.time(zman.at.toLocalTime())
                    val today = zman.at.toLocalDate() == now.toLocalDate()
                    val text = if (today) "${zman.name} $time" else "${zman.name} ${dayOf(zman.at)} $time"
                    ZmanChip(text, candles = false)
                }
            }
        }

        private const val WEEKDAY_PREFIX = "יום "
    }
}

/** Device facts read on resume (not a flow). */
@Immutable
data class DeviceSnapshot(
    val battery: BatteryStatus? = null,
    val storageUsedPercent: Int? = null,
    /** The clock app's next alarm: "06:45" for the chip, and when, for "הבא בתור". */
    val nextAlarm: String? = null,
    val nextAlarmAt: LocalDateTime? = null,
    val isDefaultAssistant: Boolean = true,
    /** Calls missed today, from the call log; null without access to it. */
    val missedCallsToday: Int? = null,
    /** Minutes of screen time today; null without usage access. */
    val screenMinutesToday: Int? = null,
)

/** Everything the dashboard shows (docs/design/screens.md §1), already formatted. */
@Immutable
data class HomeUiState(
    @StringRes val greeting: Int = R.string.greeting_morning,
    val dateLine: String = "",
    val hebrewDate: String = "",
    val device: DeviceSnapshot = DeviceSnapshot(),
    /** The zmanim chip, as set in settings; null when it is off or there is nothing to show. */
    val zmanChip: ZmanChip? = null,
    val upcoming: List<UpcomingItem> = emptyList(),
    /** The notes and the lists together, the pinned ones first and then by their last change, a few of them. */
    val notes: List<Note> = emptyList(),
    /** The rows of the lists by the note's id, for their cards. */
    val noteItems: Map<Long, List<NoteItem>> = emptyMap(),
    /** How many notes there are that are not lists. */
    val notesCount: Int = 0,
    val pendingReminders: Int = 0,
    /** Open reminders due today, for "נתונים" (U20). */
    val remindersToday: Int = 0,
    /** Today's daf, "ערכין כ״ט", for "נתונים". */
    val dafYomi: String? = null,
    /** The tiles of "נתונים", in order (U20). */
    val stats: List<HomeStat> = HomeStat.DEFAULT,
    val openListItems: Int = 0,
    /** "פעולות מומלצות", ranked on the device (docs/design/screens.md §1). */
    val suggested: List<RankedSuggestion> = emptyList(),
    /** "גישה מהירה" (U19): the actions the user chose, in order. */
    val quick: List<Action> = emptyList(),
    /** The user's own actions (U17), for "עריכה" of "גישה מהירה". */
    val personal: List<Action> = emptyList(),
    /** The live state of the switches that suggested actions turn over (ADR-0019). */
    val switches: Map<Switch, SwitchState> = emptyMap(),
    /** The welcome card, until the onboarding is finished or put off (docs/design/screens.md §11). */
    val showWelcome: Boolean = false,
    /** What the last update brought, until it is read or put away ("מה חדש", docs/design/screens.md §12). */
    val whatsNew: List<Change> = emptyList(),
    /** The sections under the header, in the user's order, and which are hidden (docs/design/screens.md §1). */
    val layout: HomeLayout = HomeLayout(),
    /** "אוטומציות": a card for each automation, the newest first (docs/design/screens.md §1). */
    val automations: List<AutomationCard> = emptyList(),
    /** "השהיית כל האוטומציות" is on: the section's badge says so. */
    val automationsPaused: Boolean = false,
    val loading: Boolean = true,
) {
    /** The sections that are shown, in order. */
    val sections: List<HomeSection> get() = layout.visible

    companion object {
        const val UPCOMING_LIMIT = 3
        const val NOTES_LIMIT = 4
        const val SUGGESTED_LIMIT = 8

        /** The id of the alarm's row in "הבא בתור"; reminders have positive ids. */
        const val ALARM_ID = -1L

        fun build(
            now: LocalDateTime,
            zone: ZoneId,
            words: HebrewDates.DayWords,
            reminders: List<Reminder>,
            notes: List<Note>,
            device: DeviceSnapshot,
            hebrewDate: String = HebrewDates.hebrewHeader(HebrewDates.dayInfo(now, zone)),
            zmanChip: ZmanChip? = null,
            noteItems: Map<Long, List<NoteItem>> = emptyMap(),
            events: List<CalendarEntry> = emptyList(),
        ): HomeUiState = HomeUiState(
            greeting = HebrewDates.greeting(now.toLocalTime()),
            dateLine = HebrewDates.gregorianHeader(now.toLocalDate()),
            hebrewDate = hebrewDate,
            device = device,
            zmanChip = zmanChip,
            upcoming = upcoming(now, zone, words, reminders, device.nextAlarmAt, events),
            notes = notes.take(NOTES_LIMIT),
            noteItems = noteItems,
            notesCount = notes.count { !it.checklist },
            pendingReminders = reminders.size,
            remindersToday = reminders.count { reminder ->
                !reminder.done &&
                    Instant.ofEpochMilli(reminder.triggerAt).atZone(zone).toLocalDate() == now.toLocalDate()
            },
            dafYomi = runCatching { DafYomi.of(now.toLocalDate()) }.getOrNull(),
            openListItems = notes.filter {
                it.checklist
            }.sumOf { list -> noteItems[list.id].orEmpty().count { !it.done } },
            loading = false,
        )

        /**
         * Pending reminders, the calendar's coming [events] and the next alarm, soonest first (overdue reminders stay,
         * first), at most a few.
         */
        fun upcoming(
            now: LocalDateTime,
            zone: ZoneId,
            words: HebrewDates.DayWords,
            reminders: List<Reminder>,
            alarm: LocalDateTime?,
            events: List<CalendarEntry> = emptyList(),
        ): List<UpcomingItem> {
            fun item(id: Long, at: LocalDateTime, text: String, kind: UpcomingKind) = UpcomingItem(
                id = id,
                time = HebrewDates.time(at.toLocalTime()),
                day = HebrewDates.dayWord(at.toLocalDate(), now.toLocalDate(), words),
                text = text,
                kind = kind,
                overdue = at.isBefore(now),
            )
            val rows = reminders.map { r ->
                val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(r.triggerAt), zone)
                val repeating = r.repeat != io.github.efrul.ozersheli.data.model.ReminderRepeat.NONE
                val kind = if (repeating) UpcomingKind.REPEATING else UpcomingKind.REMINDER
                at to item(r.id, at, r.text, kind).copy(at = r.triggerAt)
            } + events.filter { !it.allDay && it.start.isAfter(now) }.map { e ->
                // Rounded up: 19 minutes and a half is "בעוד 20 דק׳", and half a minute "בעוד דקה".
                val minutes = (Duration.between(now, e.start).seconds + 59) / 60
                e.start to item(e.eventId, e.start, e.title, UpcomingKind.EVENT).copy(
                    minutesAway = minutes.takeIf { it <= SOON_MINUTES },
                    event = CalendarEventRef(e.eventId, e.beginMillis, e.endMillis, e.own),
                )
            } + listOfNotNull(alarm?.let { it to item(ALARM_ID, it, "", UpcomingKind.ALARM) })
            return rows.sortedBy { it.first }.take(UPCOMING_LIMIT).map { it.second }
        }

        /** An event that starts within this many minutes says in how many ("בעוד 19 דק׳"). */
        private const val SOON_MINUTES = 60L
    }
}

/** Today's daf yomi (Bavli), from KosherJava in `:core:builtins`. */
internal object DafYomi {
    private val dates by lazy { CoreHebrewDates() }

    fun of(date: java.time.LocalDate): String? = dates.dafYomi(date)
}
