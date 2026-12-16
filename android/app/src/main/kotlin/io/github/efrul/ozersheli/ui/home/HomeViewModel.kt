package io.github.efrul.ozersheli.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.platform.HebrewDates
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime

class HomeViewModel(private val graph: AppGraph) : ViewModel() {
    private val device = MutableStateFlow(DeviceSnapshot())

    /** Minute ticks, so the greeting and "הבא בתור" stay current. */
    private val clock = flow {
        while (true) {
            emit(LocalDateTime.now(graph.clock))
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
        }
    }

    val state: StateFlow<HomeUiState> = combine(
        clock,
        graph.reminders.pending,
        graph.lists.summaries,
        graph.notes.notes,
        device,
    ) { now, reminders, lists, notes, snapshot ->
        HomeUiState.build(
            now = now,
            zone = graph.clock.zone,
            tomorrowWord = graph.context.getString(R.string.time_tomorrow),
            reminders = reminders,
            lists = lists,
            notes = notes,
            device = snapshot,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** Battery, storage, next alarm and the assistant role change outside the app: read them on resume. */
    fun refreshDevice() {
        val info = graph.deviceInfo
        device.value = DeviceSnapshot(
            battery = runCatching { info.battery() }.getOrNull(),
            storageUsedPercent = runCatching { info.storage().usedPercent }.getOrNull(),
            nextAlarm = info.nextAlarm()?.let {
                HebrewDates.time(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), graph.clock.zone).toLocalTime())
            },
            isDefaultAssistant = graph.capabilities.isDefaultAssistant(),
        )
    }

    fun completeReminder(id: Long) {
        viewModelScope.launch {
            val updated = graph.reminders.complete(id) ?: return@launch
            if (updated.done) graph.reminderScheduler.cancel(id) else graph.reminderScheduler.schedule(updated)
        }
    }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
