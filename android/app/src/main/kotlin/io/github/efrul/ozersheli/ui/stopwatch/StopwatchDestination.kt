package io.github.efrul.ozersheli.ui.stopwatch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.stopwatch.Stopwatch
import io.github.efrul.ozersheli.stopwatch.Timers
import kotlinx.coroutines.delay

/** The screen's taps, straight to the app's one [Stopwatch] and [Timers], which keep their state and notifications. */
class GraphStopwatchActions(private val stopwatch: Stopwatch, private val timers: Timers) : StopwatchActions {
    override fun start() {
        stopwatch.start()
    }

    override fun pause() {
        stopwatch.pause()
    }

    override fun lap() {
        stopwatch.lap()
    }

    override fun reset() = stopwatch.reset()

    override fun startTimer(millis: Long, label: String?) {
        timers.start(millis, label)
    }

    override fun pauseTimer(id: String) = timers.pause(id)

    override fun resumeTimer(id: String) = timers.resume(id)

    override fun addMinute(id: String) = timers.addMinute(id)

    override fun cancelTimer(id: String) = timers.cancel(id)
}

/**
 * The stopwatch screen in the app, on [initialTab]. The time on it moves every tenth of a second, and only while the
 * stopwatch or a timer runs; otherwise nothing redraws.
 */
@Composable
fun StopwatchDestination(graph: AppGraph, initialTab: Int, onBack: () -> Unit) {
    val stopwatch by graph.stopwatch.state.collectAsStateWithLifecycle()
    val timers by graph.timers.timers.collectAsStateWithLifecycle()
    var tab by rememberSaveable {
        mutableStateOf(StopwatchTab.entries.getOrElse(initialTab) { StopwatchTab.STOPWATCH })
    }
    val ticking = stopwatch.running || timers.any { it.running }
    val now by produceState(graph.clock.millis(), ticking, stopwatch, timers) {
        value = graph.clock.millis()
        while (ticking) {
            delay(TICK_MS)
            value = graph.clock.millis()
        }
    }
    val actions = remember(graph) { GraphStopwatchActions(graph.stopwatch, graph.timers) }
    StopwatchScreen(
        stopwatch = stopwatch,
        timers = timers,
        now = now,
        tab = tab,
        onTab = { tab = it },
        actions = actions,
        onBack = onBack,
    )
}

private const val TICK_MS = 100L
