package io.github.efrul.ozersheli.ui.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.platform.BatteryStatus
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.automations.AutomationCard
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What a row of "הבא בתור" is: a reminder, a repeating one, or the clock app's next alarm. */
enum class UpcomingKind { REMINDER, REPEATING, ALARM }

/**
 * A row of "הבא בתור" (docs/design/screens.md §1): the [time] in large type with its [day] under it ("היום", "מחר"),
 * the text, and what it is ([kind]: "תזכורת", "תזכורת חוזרת", "שעון מעורר").
 */
@Immutable
data class UpcomingItem(
    val id: Long,
    val time: String,
    val day: String,
    val text: String,
    val kind: UpcomingKind,
    val overdue: Boolean,
) {
    val repeating: Boolean get() = kind == UpcomingKind.REPEATING
}

/**
 * The header's zmanim chip (docs/design/screens.md §1): "שקיעה 16:38", or candle lighting "שישי 16:05". A tap asks the
 * assistant [ask] ("מתי השקיעה"), so the card shows the time with its opinions.
 */
@Immutable
data class ZmanChip(val text: String, val candles: Boolean, val ask: String) {
    companion object {
        /**
         * The chip for [choice]: the next zman of [day] ("שקיעה 16:38"; after nightfall, tomorrow's first from
         * [tomorrow]: "זריחה מחר 06:38"), the coming candle lighting ("שישי 16:05"), or nothing.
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
                    ZmanChip("${dayOf(at)} ${HebrewDates.time(at.toLocalTime())}", candles = true, ask = ASK_CANDLES)
                }

                HomeZmanChip.NEXT -> (day.nextZman ?: tomorrow()?.nextZman)?.let { zman ->
                    val time = HebrewDates.time(zman.at.toLocalTime())
                    val today = zman.at.toLocalDate() == now.toLocalDate()
                    val text = if (today) "${zman.name} $time" else "${zman.name} ${dayOf(zman.at)} $time"
                    val ask = if (today) "מתי ${zman.name}" else "מתי ${zman.name} ${dayOf(zman.at)}"
                    ZmanChip(text, candles = false, ask = ask)
                }
            }
        }

        private const val WEEKDAY_PREFIX = "יום "
        private const val ASK_CANDLES = "מתי הדלקת נרות"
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
    val lists: List<ListSummary> = emptyList(),
    /** The open items' texts by list id, for each card's items line (the design review, D18). */
    val listItems: Map<Long, List<String>> = emptyMap(),
    val notes: List<Note> = emptyList(),
    val notesCount: Int = 0,
    val pendingReminders: Int = 0,
    val openListItems: Int = 0,
    /** "פעולות מומלצות", ranked on the device (docs/design/screens.md §1). */
    val suggested: List<RankedSuggestion> = emptyList(),
    /** The welcome card, until the onboarding is finished or put off (docs/design/screens.md §11). */
    val showWelcome: Boolean = false,
    /** The sections shown under the header, in the order set in "מראה" (docs/design/screens.md §10). */
    val sections: List<HomeSection> = HomeSection.entries,
    /** "אוטומציות": a card for each automation, the newest first (docs/design/screens.md §1). */
    val automations: List<AutomationCard> = emptyList(),
    /** "השהיית כל האוטומציות" is on: the section's badge says so. */
    val automationsPaused: Boolean = false,
    val loading: Boolean = true,
) {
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
            lists: List<ListSummary>,
            notes: List<Note>,
            device: DeviceSnapshot,
            hebrewDate: String = HebrewDates.hebrewHeader(HebrewDates.dayInfo(now, zone)),
            zmanChip: ZmanChip? = null,
            listItems: Map<Long, List<String>> = emptyMap(),
        ): HomeUiState = HomeUiState(
            greeting = HebrewDates.greeting(now.toLocalTime()),
            dateLine = HebrewDates.gregorianHeader(now.toLocalDate()),
            hebrewDate = hebrewDate,
            device = device,
            zmanChip = zmanChip,
            upcoming = upcoming(now, zone, words, reminders, device.nextAlarmAt),

            lists = lists,
            listItems = listItems,
            notes = notes.take(NOTES_LIMIT),
            notesCount = notes.size,
            pendingReminders = reminders.size,
            openListItems = lists.sumOf { it.total - it.doneCount },
            loading = false,
        )

        /** Pending reminders and the next alarm, soonest first (overdue reminders stay, first), at most a few. */
        fun upcoming(
            now: LocalDateTime,
            zone: ZoneId,
            words: HebrewDates.DayWords,
            reminders: List<Reminder>,
            alarm: LocalDateTime?,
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
                at to item(r.id, at, r.text, if (repeating) UpcomingKind.REPEATING else UpcomingKind.REMINDER)
            } + listOfNotNull(alarm?.let { it to item(ALARM_ID, it, "", UpcomingKind.ALARM) })
            return rows.sortedBy { it.first }.take(UPCOMING_LIMIT).map { it.second }
        }
    }
}
