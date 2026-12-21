package io.github.efrul.ozersheli.stopwatch

import android.content.Context
import java.time.Clock

/** Where the stopwatch keeps its start, so that it survives the app being closed. */
interface StopwatchStore {
    /** The start in epoch millis, or null when it is not running. */
    var startedAt: Long?
}

/** In the app's own preferences: one number. */
class PrefsStopwatchStore(context: Context) : StopwatchStore {
    private val prefs = context.getSharedPreferences("stopwatch", Context.MODE_PRIVATE)

    override var startedAt: Long?
        get() = prefs.getLong(KEY, 0L).takeIf { it > 0L }
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY) else putLong(KEY, value) }.apply()
        }

    private companion object {
        const val KEY = "started_at"
    }
}

/** What the user sees of the stopwatch outside the assistant: a notification while it runs. */
interface StopwatchDisplay {
    fun showRunning(startedAt: Long)

    fun showStopped(elapsedMillis: Long)

    fun hide()
}

/**
 * The assistant's own stopwatch (docs/skills-system/builtins.md, 0.3). Clock apps offer none to other apps: AOSP's
 * DeskClock exports only alarms and timers, and Google Clock's stopwatch shortcut is closed to other apps
 * (docs/research/app-integrations.md §6). It measures from a start kept in [store], so it runs on with the app closed,
 * and shows a notification with a running chronometer and a stop button while it runs.
 */
class Stopwatch(private val store: StopwatchStore, private val clock: Clock, private val display: StopwatchDisplay) {
    val startedAt: Long? get() = store.startedAt

    /** How long it has run, or null when it is not running. A clock set back shows zero rather than a minus. */
    fun elapsedMillis(): Long? = store.startedAt?.let { (clock.millis() - it).coerceAtLeast(0L) }

    /** Starts it, unless it is running already. True when it started now. */
    @Synchronized
    fun start(): Boolean {
        if (store.startedAt != null) return false
        val now = clock.millis()
        store.startedAt = now
        display.showRunning(now)
        return true
    }

    /** Stops it, and says how long it ran; null when it was not running. */
    @Synchronized
    fun stop(): Long? {
        val elapsed = elapsedMillis() ?: return null
        store.startedAt = null
        display.showStopped(elapsed)
        return elapsed
    }

    /** Undoes a start: as if it never ran. */
    @Synchronized
    fun cancel() {
        store.startedAt = null
        display.hide()
    }

    /** Undoes a stop: it runs on from its first start. */
    @Synchronized
    fun resume(startedAt: Long) {
        store.startedAt = startedAt
        display.showRunning(startedAt)
    }

    /** Shows its notification again if it is running: a force stop and a reboot take it away, and the start is kept. */
    @Synchronized
    fun restore() {
        store.startedAt?.let(display::showRunning)
    }

    companion object {
        /** "05:12", or "1:05:12" past an hour: how the notification shows a stopped time. */
        fun clockText(elapsedMillis: Long): String {
            val total = elapsedMillis / 1000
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
