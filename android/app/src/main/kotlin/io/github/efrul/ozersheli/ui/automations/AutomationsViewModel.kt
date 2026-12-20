package io.github.efrul.ozersheli.ui.automations

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.automations.AutomationShortcuts
import io.github.efrul.ozersheli.engine.FireOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

/** The app's words for the automation screens. */
fun automationStrings(context: Context) = AutomationStrings(
    today = context.getString(R.string.time_today),
    tomorrow = context.getString(R.string.time_tomorrow),
    yesterday = context.getString(R.string.time_yesterday),
    moment = context.getString(R.string.automation_moment),
    lastRun = context.getString(R.string.automation_last_run),
    nextRun = context.getString(R.string.automation_next_run),
    notYet = context.getString(R.string.automation_not_yet),
    off = context.getString(R.string.automation_off),
)

/**
 * The automations screen (docs/design/screens.md §7) and the log of their runs. Turning one on or off arms or disarms
 * it in the app's scope, so leaving the screen does not cut it short.
 */
class AutomationsViewModel(private val graph: AppGraph) : ViewModel() {
    private val strings = automationStrings(graph.context)

    val state: StateFlow<AutomationsUiState> =
        combine(graph.automations.automations, graph.settings.automationsPaused) { automations, paused ->
            AutomationsUiState.build(automations, paused, Instant.now(graph.clock), graph.clock.zone, strings)
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationsUiState())

    val runs: StateFlow<AutomationRunsUiState> =
        combine(graph.automations.recentRuns(LOG), graph.automations.automations) { runs, automations ->
            AutomationRunsUiState.build(runs, automations, Instant.now(graph.clock), graph.clock.zone, strings)
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationRunsUiState())

    fun setEnabled(id: String, enabled: Boolean) {
        graph.appScope.launch { graph.automationManager.setEnabled(id, enabled) }
    }

    /** "השהיית כל האוטומציות": while on, a trigger that fires runs nothing. */
    fun setPaused(paused: Boolean) {
        graph.appScope.launch { graph.settings.setAutomationsPaused(paused) }
    }

    private companion object {
        /** How many runs the log shows. */
        const val LOG = 200
    }
}

/**
 * One automation (docs/design/screens.md §7): its blocks, its runs, and what can be done with it. "הרצה עכשיו" runs
 * in the app's scope, and what the steps said comes back in [messages].
 */
class AutomationViewModel(private val graph: AppGraph, private val id: String) : ViewModel() {
    private val strings = automationStrings(graph.context)
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** What a run by hand said ("הדלקתי את הפנס"), or why nothing ran. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val canPin = AutomationShortcuts.canPin(graph.context)

    val state: StateFlow<AutomationDetailUiState> =
        combine(graph.automations.observe(id), graph.automations.runs(id)) { automation, runs ->
            AutomationDetailUiState.build(automation, runs, Instant.now(graph.clock), graph.clock.zone, strings)
                .copy(canPin = canPin)
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationDetailUiState())

    fun setEnabled(enabled: Boolean) {
        graph.appScope.launch { graph.automationManager.setEnabled(id, enabled) }
    }

    fun rename(name: String) {
        graph.appScope.launch {
            graph.automationManager.rename(id, name)?.let { AutomationShortcuts.update(graph.context, it) }
        }
    }

    /** Asks the launcher to pin a shortcut that runs this automation; says so when it would not ask. */
    fun pin() {
        graph.appScope.launch {
            val saved = graph.automations.get(id) ?: return@launch
            if (!AutomationShortcuts.pin(graph.context, saved)) {
                _messages.emit(graph.context.getString(R.string.automation_shortcut_failed))
            }
        }
    }

    fun runNow() {
        graph.appScope.launch {
            val run = graph.automationManager.runNow(id)
            val context = graph.context
            val message = when {
                run == null -> context.getString(R.string.automation_run_now_nothing)

                run.outcome == FireOutcome.MANUAL ->
                    run.say.ifBlank { null } ?: context.getString(R.string.automation_run_now_done)

                // The steps say why in Hebrew; the error is for the log, in English.
                else -> run.say.ifBlank { null } ?: context.getString(R.string.automation_run_now_failed)
            }
            _messages.emit(message)
        }
    }

    fun delete() {
        graph.appScope.launch {
            graph.automationManager.delete(id)
            AutomationShortcuts.disable(graph.context, id)
        }
    }
}
