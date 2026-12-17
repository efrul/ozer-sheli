package io.github.efrul.ozersheli.ui.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.platform.BatteryStatus
import io.github.efrul.ozersheli.platform.HebrewDates
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** A reminder in "הבא בתור". */
@Immutable
data class UpcomingItem(val id: Long, val time: String, val text: String, val repeating: Boolean, val overdue: Boolean)

/** Device facts read on resume (not a flow). */
@Immutable
data class DeviceSnapshot(
    val battery: BatteryStatus? = null,
    val storageUsedPercent: Int? = null,
    val nextAlarm: String? = null,
    val isDefaultAssistant: Boolean = true,
)

/** Everything the dashboard shows (docs/design/screens.md §1), already formatted. */
@Immutable
data class HomeUiState(
    @StringRes val greeting: Int = R.string.greeting_morning,
    val dateLine: String = "",
    val hebrewDate: String = "",
    val device: DeviceSnapshot = DeviceSnapshot(),
    val upcoming: List<UpcomingItem> = emptyList(),
    val lists: List<ListSummary> = emptyList(),
    val notes: List<Note> = emptyList(),
    val notesCount: Int = 0,
    val pendingReminders: Int = 0,
    val openListItems: Int = 0,
    /** "פעולות מומלצות", ranked on the device (docs/design/screens.md §1). */
    val suggested: List<RankedSuggestion> = emptyList(),
    /** The welcome card, until the onboarding is finished or put off (docs/design/screens.md §11). */
    val showWelcome: Boolean = false,
    val loading: Boolean = true,
) {
    companion object {
        const val UPCOMING_LIMIT = 3
        const val NOTES_LIMIT = 4
        const val SUGGESTED_LIMIT = 8

        fun build(
            now: LocalDateTime,
            zone: ZoneId,
            tomorrowWord: String,
            reminders: List<Reminder>,
            lists: List<ListSummary>,
            notes: List<Note>,
            device: DeviceSnapshot,
            hebrewDate: String = HebrewDates.hebrewHeader(HebrewDates.dayInfo(now, zone)),
        ): HomeUiState = HomeUiState(
            greeting = HebrewDates.greeting(now.toLocalTime()),
            dateLine = HebrewDates.gregorianHeader(now.toLocalDate()),
            hebrewDate = hebrewDate,
            device = device,
            upcoming = reminders.take(UPCOMING_LIMIT).map { r ->
                val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(r.triggerAt), zone)
                UpcomingItem(
                    id = r.id,
                    time = HebrewDates.relative(at, now, tomorrowWord),
                    text = r.text,
                    repeating = r.repeat != io.github.efrul.ozersheli.data.model.ReminderRepeat.NONE,
                    overdue = at.isBefore(now),
                )
            },
            lists = lists,
            notes = notes.take(NOTES_LIMIT),
            notesCount = notes.size,
            pendingReminders = reminders.size,
            openListItems = lists.sumOf { it.total - it.doneCount },
            loading = false,
        )
    }
}
