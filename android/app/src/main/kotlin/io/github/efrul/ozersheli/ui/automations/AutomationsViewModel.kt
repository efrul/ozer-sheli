package io.github.efrul.ozersheli.ui.automations

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

/** The app's words for the automation screens. */
fun automationStrings(context: Context) = AutomationStrings(
    today = context.getString(R.string.time_today),
    tomorrow = context.getString(R.string.time_tomorrow),
    yesterday = context.getString(R.string.time_yesterday),
    moment = context.getString(R.string.automation_moment),
    lastRun = context.getString(R.string.automation_last_run),
    nextRun = context.getString(R.string.automation_will_run),
    notYet = context.getString(R.string.automation_not_yet),
    off = context.getString(R.string.automation_off),
)

/**
 * The automations screen (docs/design/screens.md §7) with the log of their runs. Turning one on or off arms or disarms
 * it in the app's scope, so leaving the screen does not cut it short.
 */
class AutomationsViewModel(private val graph: AppGraph) : ViewModel() {
    private val strings = automationStrings(graph.context)
    private val pieces = AutomationPieces(graph.context)

    /** Counts the times to look again at what the phone allows, and at the clock. */
    private val looks = MutableStateFlow(0)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<AutomationsUiState> =
        combine(graph.automations.automations, graph.settings.automationsPaused, looks) { automations, paused, _ ->
            AutomationsUiState.build(automations, paused, Instant.now(graph.clock), graph.clock.zone, strings, pieces) {
                it.granted(graph.context, graph.capabilities)
            }
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationsUiState())

    val extras: StateFlow<AutomationsExtras> = combine(
        graph.automations.recentRuns(LOG),
        graph.automations.automations,
        graph.settings.listenInBackground,
        message,
        looks,
    ) { runs, automations, listening, message, _ ->
        AutomationsExtras(
            history = RunDay.of(runs, automations, Instant.now(graph.clock), graph.clock.zone, strings),
            listening = listening,
            assistant = graph.capabilities.isDefaultAssistant(),
            message = message,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationsExtras())

    /** Back on the screen: an access may have been given in the system's settings. */
    fun refresh() = looks.update { it + 1 }

    /** Says [text] once on the screen ("שמרתי את האוטומציה."). */
    fun say(text: String) {
        message.value = text
    }

    fun messageShown() {
        message.value = null
    }

    /** Whether [text] is a request for an automation, with when and what, that its page can start from. */
    suspend fun understands(text: String): Boolean {
        val parts = runCatching { graph.engine.draft(text) }.getOrNull()
        return parts?.trigger != null && parts.steps.isNotEmpty()
    }

    fun setEnabled(id: String, enabled: Boolean) {
        graph.appScope.launch { graph.automationManager.setEnabled(id, enabled) }
    }

    /** "השהיית הכול": while on, a trigger that fires runs nothing. */
    fun setPaused(paused: Boolean) {
        graph.appScope.launch { graph.settings.setAutomationsPaused(paused) }
    }

    /** Listens to the phone while the app is closed too (docs/platform/automation.md §4). */
    fun setListenInBackground(on: Boolean) {
        graph.appScope.launch { graph.settings.setListenInBackground(on) }
    }

    private companion object {
        /** How many runs the log shows. */
        const val LOG = 200
    }
}
