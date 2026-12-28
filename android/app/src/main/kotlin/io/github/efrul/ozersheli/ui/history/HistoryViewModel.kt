package io.github.efrul.ozersheli.ui.history

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.settings.versionName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** History (docs/design/screens.md §13): the latest requests by day, and their export. */
class HistoryViewModel(private val graph: AppGraph) : ViewModel() {
    private val words = HebrewDates.DayWords(
        today = graph.context.getString(R.string.time_today),
        tomorrow = graph.context.getString(R.string.time_tomorrow),
        yesterday = graph.context.getString(R.string.time_yesterday),
    )

    val state: StateFlow<HistoryUiState> = combine(graph.history.recent(LIMIT), graph.settings.assistant) {
            entries,
            assistant,
        ->
        HistoryUiState.build(entries, LocalDate.now(graph.clock), graph.clock.zone, words, assistant.historyEnabled)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    /** Deletes request [id]; [onDeleted] then gets what brings it back, also after the screen was left. */
    fun delete(id: Long, onDeleted: (undo: () -> Unit) -> Unit) {
        viewModelScope.launch {
            val entry = graph.history.delete(id) ?: return@launch
            onDeleted { graph.appScope.launch { graph.history.restore(entry) } }
        }
    }

    fun clear() {
        viewModelScope.launch { graph.history.clear() }
    }

    /** Writes the export file and hands back the share sheet for it. */
    suspend fun export(): Intent = withContext(Dispatchers.IO) {
        val now = Instant.now(graph.clock)
        val text = HistoryExport.json(graph.history.all(), versionName(graph.context), now, graph.clock.zone)
        val file = HistoryExport.write(graph.context, text, now.atZone(graph.clock.zone).toLocalDate())
        HistoryExport.share(graph.context, file)
    }

    private companion object {
        const val LIMIT = 300
    }
}

/** How a request ended, for its icon. */
enum class HistoryOutcome { DONE, ASKED, NOT_UNDERSTOOD, FAILED }

data class HistoryRow(
    val id: Long,
    val text: String,
    /** "תזכורת: מחר ב-08:00, לקנות חלב"; null when it was not understood or not recorded. */
    val understood: String?,
    val said: String?,
    val time: String,
    val outcome: HistoryOutcome,
    /** The tool it ran as, when it was done: "להריץ שוב" runs the same words as it, not as a new choice (U54). */
    val toolId: String? = null,
)

data class HistoryGroup(val title: String, val rows: List<HistoryRow>)

data class HistoryUiState(
    val groups: List<HistoryGroup> = emptyList(),
    val enabled: Boolean = true,
    val loading: Boolean = true,
) {
    companion object {
        private val TIME = DateTimeFormatter.ofPattern("HH:mm")

        /** [entries] (newest first) by day: "היום", "אתמול", then "יום שלישי, 15.12". */
        fun build(
            entries: List<HistoryEntry>,
            today: LocalDate,
            zone: ZoneId,
            words: HebrewDates.DayWords,
            enabled: Boolean,
        ): HistoryUiState {
            val groups = entries.groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }
                .map { (day, list) ->
                    HistoryGroup(
                        title = dayTitle(day, today, words),
                        rows = list.map { entry ->
                            HistoryRow(
                                id = entry.id,
                                text = entry.text,
                                understood = entry.understood,
                                said = entry.say,
                                time = TIME.format(Instant.ofEpochMilli(entry.createdAt).atZone(zone)),
                                outcome = outcome(entry.outcome),
                                toolId = entry.toolId.takeIf { outcome(entry.outcome) == HistoryOutcome.DONE },
                            )
                        },
                    )
                }
            return HistoryUiState(groups, enabled, loading = false)
        }

        /** "היום", "אתמול", "יום שלישי, 15 בדצמבר". */
        private fun dayTitle(day: LocalDate, today: LocalDate, words: HebrewDates.DayWords): String = when (day) {
            today -> words.today
            today.minusDays(1) -> words.yesterday
            else -> "${HebrewDates.weekday(day)}, ${HebrewDates.dayMonth(day)}"
        }

        private fun outcome(value: String): HistoryOutcome = when (value) {
            "done" -> HistoryOutcome.DONE
            "failed" -> HistoryOutcome.FAILED
            "not_understood" -> HistoryOutcome.NOT_UNDERSTOOD
            else -> HistoryOutcome.ASKED
        }
    }
}
