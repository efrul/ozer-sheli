package io.github.efrul.ozersheli.stopwatch

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock

/**
 * Where the stopwatch is: [runningSince] is the start of the stretch it is running now (epoch millis, null while paused
 * or off), [banked] what it ran before its last pause, and [laps] the total time at each "הקפה", oldest first. All of it
 * is kept, so the time is right after the process was stopped (docs/design/screens.md §16).
 */
data class StopwatchState(val runningSince: Long? = null, val banked: Long = 0L, val laps: List<Long> = emptyList()) {
    val running: Boolean get() = runningSince != null

    /** Running or paused: anything but off. */
    val active: Boolean get() = running || banked > 0L || laps.isNotEmpty()

    /** How long it has run at [now]. A clock set back counts the stretch as zero rather than a minus. */
    fun elapsed(now: Long): Long = banked + (runningSince?.let { (now - it).coerceAtLeast(0L) } ?: 0L)

    /** How long the lap now running has run: from the last "הקפה", or from the start. */
    fun currentLap(now: Long): Long = elapsed(now) - (laps.lastOrNull() ?: 0L)

    /** Each lap's own length, oldest first. */
    val lapLengths: List<Long> get() = laps.mapIndexed { i, at -> at - (if (i == 0) 0L else laps[i - 1]) }

    companion object {
        val OFF = StopwatchState()
    }
}

/** Where the stopwatch keeps its [StopwatchState], so that it survives the app being closed. */
interface StopwatchStore {
    var state: StopwatchState
}

/**
 * In the app's own preferences. `started_at` is the key of 0.3, which kept only the start: a stopwatch that ran then
 * reads as running since it, with nothing banked.
 */
class PrefsStopwatchStore(context: Context) : StopwatchStore {
    private val prefs = context.getSharedPreferences("stopwatch", Context.MODE_PRIVATE)

    override var state: StopwatchState
        get() = StopwatchState(
            runningSince = prefs.getLong(STARTED_AT, 0L).takeIf { it > 0L },
            banked = prefs.getLong(BANKED, 0L),
            laps = prefs.getString(LAPS, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() },
        )
        set(value) {
            prefs.edit().apply {
                if (value.runningSince == null) remove(STARTED_AT) else putLong(STARTED_AT, value.runningSince)
                if (value.banked == 0L) remove(BANKED) else putLong(BANKED, value.banked)
                if (value.laps.isEmpty()) remove(LAPS) else putString(LAPS, value.laps.joinToString(","))
            }.apply()
        }

    private companion object {
        const val STARTED_AT = "started_at"
        const val BANKED = "banked"
        const val LAPS = "laps"
    }
}

/** What the user sees of the stopwatch outside the app: a notification while it is running or paused. */
interface StopwatchDisplay {
    /** Running or paused, with its laps. */
    fun show(state: StopwatchState)

    fun showStopped(elapsedMillis: Long)

    fun hide()
}

/**
 * The assistant's own stopwatch (docs/skills-system/builtins.md, docs/design/screens.md §16). Clock apps offer none to
 * other apps: AOSP's DeskClock exports only alarms and timers, and Google Clock's stopwatch shortcut is closed to other
 * apps (docs/research/app-integrations.md §6). It measures from what [store] keeps, so it runs on with the app closed,
 * and shows a notification with a running chronometer and its actions while it is on.
 */
class Stopwatch(private val store: StopwatchStore, private val clock: Clock, private val display: StopwatchDisplay) {
    private val current = MutableStateFlow(store.state)

    /** Its state, for the screen. */
    val state: StateFlow<StopwatchState> = current.asStateFlow()

    val running: Boolean get() = current.value.running

    /** How long it has run, or null when it is off. */
    fun elapsedMillis(): Long? = current.value.takeIf { it.active }?.elapsed(clock.millis())

    /** Starts it, or goes on after a pause. False when it was running already. */
    @Synchronized
    fun start(): Boolean {
        val state = current.value
        if (state.running) return false
        put(state.copy(runningSince = clock.millis()))
        return true
    }

    /** Pauses it, keeping the time. False when it was not running. */
    @Synchronized
    fun pause(): Boolean {
        val state = current.value
        if (!state.running) return false
        put(StopwatchState(runningSince = null, banked = state.elapsed(clock.millis()), laps = state.laps))
        return true
    }

    /** Marks a lap at the time now. False when it is not running. */
    @Synchronized
    fun lap(): Boolean {
        val state = current.value
        if (!state.running) return false
        put(state.copy(laps = state.laps + state.elapsed(clock.millis())))
        return true
    }

    /** Stops it, and says how long it ran; null when it was off. The notification says the time for a while. */
    @Synchronized
    fun stop(): Long? {
        val elapsed = elapsedMillis() ?: return null
        store.state = StopwatchState.OFF
        current.value = StopwatchState.OFF
        display.showStopped(elapsed)
        return elapsed
    }

    /** Turns it off without a word: "איפוס", and the undo of a start. */
    @Synchronized
    fun reset() {
        store.state = StopwatchState.OFF
        current.value = StopwatchState.OFF
        display.hide()
    }

    /** Puts it back as it was: the undo of a stop or a pause. */
    @Synchronized
    fun set(state: StopwatchState) {
        if (state.active) put(state) else reset()
    }

    /** Shows its notification again if it is on: a force stop and a reboot take it away, and the state is kept. */
    @Synchronized
    fun restore() {
        current.value = store.state
        current.value.takeIf { it.active }?.let(display::show)
    }

    private fun put(state: StopwatchState) {
        store.state = state
        current.value = state
        display.show(state)
    }

    companion object {
        /** "05:12", or "1:05:12" past an hour. */
        fun clockText(elapsedMillis: Long): String {
            val total = elapsedMillis.coerceAtLeast(0L) / 1000
            val hours = total / 3600
            val minutes = total % 3600 / 60
            val seconds = total % 60
            return if (hours > 0) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%02d:%02d".format(minutes, seconds)
            }
        }
    }
}
