package io.github.efrul.ozersheli.ui.reminders

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.platform.HebrewDates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

enum class ReminderTab(val label: Int) {
    TODAY(R.string.reminders_tab_today),
    PLANNED(R.string.reminders_tab_planned),
    DONE(R.string.reminders_tab_done),
}

@Immutable
data class ReminderRow(
    val id: Long,
    val text: String,
    val time: String,
    val repeat: ReminderRepeat,
    val done: Boolean,
    val overdue: Boolean,
    val at: LocalDateTime,
    /** [Reminder.PRIORITY_LOW], [Reminder.PRIORITY_NORMAL] or [Reminder.PRIORITY_HIGH]. */
    val priority: Int = Reminder.PRIORITY_NORMAL,
    val hebrewRule: String? = null,
    val hebrewDay: Int? = null,
    val hebrewMonth: Int? = null,
    /** How it alerts; null for what the settings say. */
    val alertStyle: AlertStyle? = null,
)

@Immutable
data class ReminderGroup(val title: String, val items: List<ReminderRow>)

@Immutable
data class RemindersUiState(
    /** What each tab has. */
    val groups: Map<ReminderTab, List<ReminderGroup>> = emptyMap(),
    val notificationsAllowed: Boolean = true,
    val loading: Boolean = true,
)

class RemindersViewModel(private val graph: AppGraph) : ViewModel() {
    private val notificationsAllowed = MutableStateFlow(true)

    val state: StateFlow<RemindersUiState> = combine(
        graph.reminders.pending,
        graph.reminders.done,
        notificationsAllowed,
    ) { pending, done, allowed ->
        val now = LocalDateTime.now(graph.clock)
        val tomorrow = graph.context.getString(R.string.time_tomorrow)
        RemindersUiState(
            groups = ReminderTab.entries.associateWith { group(it, pending, done, now, graph.clock.zone, tomorrow) },
            notificationsAllowed = allowed,
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RemindersUiState())

    fun refreshPermissions() {
        notificationsAllowed.value = graph.capabilities.canPostNotifications()
    }

    /** Saves what the reminder dialog edited: a new reminder, or the one it opened with. */
    fun save(draft: ReminderDraft) {
        viewModelScope.launch {
            val instant = draft.at.atZone(graph.clock.zone).toInstant()
            val reminder = if (draft.id == 0L) {
                graph.reminders.create(
                    draft.text,
                    instant,
                    draft.repeat,
                    priority = draft.priority,
                    hebrewRule = draft.hebrewRule,
                    alertStyle = draft.alertStyle,
                )
            } else {
                graph.reminders.edit(
                    draft.id,
                    draft.text,
                    instant,
                    draft.repeat,
                    draft.priority,
                    draft.hebrewRule,
                    draft.alertStyle,
                ) ?: return@launch
            }
            graph.reminderScheduler.schedule(reminder)
        }
    }

    fun toggleDone(row: ReminderRow) {
        viewModelScope.launch {
            if (row.done) {
                graph.reminders.reopen(row.id)?.let { graph.reminderScheduler.schedule(it) }
            } else {
                val updated = graph.reminders.complete(row.id) ?: return@launch
                if (updated.done) graph.reminderScheduler.cancel(row.id) else graph.reminderScheduler.schedule(updated)
            }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            graph.reminderScheduler.cancel(id)
            graph.reminders.delete(id)
        }
    }

    suspend fun get(id: Long): Reminder? = graph.reminders.get(id)

    companion object {
        fun row(r: Reminder, now: LocalDateTime, zone: ZoneId, tomorrow: String): ReminderRow {
            val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(r.triggerAt), zone)
            return ReminderRow(
                id = r.id,
                text = r.text,
                time = HebrewDates.relative(at, now, tomorrow),
                repeat = r.repeat,
                done = r.done,
                overdue = !r.done && at.isBefore(now),
                at = at,
                priority = r.priority,
                hebrewRule = r.hebrewRule,
                hebrewDay = r.hebrewDay,
                hebrewMonth = r.hebrewMonth,
                alertStyle = r.alertStyle,
            )
        }

        /** Today: due today or overdue. Planned: later, grouped by day. Done: most recent first. */
        fun group(
            tab: ReminderTab,
            pending: List<Reminder>,
            done: List<Reminder>,
            now: LocalDateTime,
            zone: ZoneId,
            tomorrow: String,
        ): List<ReminderGroup> {
            val today = now.toLocalDate()
            return when (tab) {
                ReminderTab.TODAY -> {
                    val rows = pending.map {
                        row(it, now, zone, tomorrow)
                    }.filter { !it.at.toLocalDate().isAfter(today) }
                    if (rows.isEmpty()) emptyList() else listOf(ReminderGroup(HebrewDates.dayMonth(today), rows))
                }

                ReminderTab.PLANNED -> pending.map { row(it, now, zone, tomorrow) }
                    .filter { it.at.toLocalDate().isAfter(today) }
                    .groupBy { it.at.toLocalDate() }
                    .map { (date, rows) -> ReminderGroup(dayTitle(date, today, tomorrow), rows) }

                ReminderTab.DONE -> {
                    val rows = done.map { row(it, now, zone, tomorrow) }
                    if (rows.isEmpty()) emptyList() else listOf(ReminderGroup("", rows))
                }
            }
        }

        private fun dayTitle(date: LocalDate, today: LocalDate, tomorrow: String): String = when (date) {
            today.plusDays(1) -> "$tomorrow, ${HebrewDates.dayMonth(date)}"
            else -> "${HebrewDates.weekday(date)}, ${HebrewDates.dayMonth(date)}"
        }
    }
}
