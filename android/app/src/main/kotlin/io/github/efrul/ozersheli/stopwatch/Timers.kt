package io.github.efrul.ozersheli.stopwatch

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import java.util.UUID

/**
 * One of the assistant's own timers (docs/design/screens.md §16). [totalMillis] is how long it was set for, with every
 * "עוד דקה". While it runs it ends at [endsAt] (epoch millis); while paused [endsAt] is null and [leftMillis] is what is
 * left. [ringing] once it has ended, until it is stopped. [label] is its name ("פסטה"), null without one.
 */
data class AppTimer(
    val id: String,
    val label: String?,
    val totalMillis: Long,
    val endsAt: Long?,
    val leftMillis: Long,
    val ringing: Boolean = false,
    val createdAt: Long,
) {
    val running: Boolean get() = endsAt != null && !ringing

    /** What is left at [now], never below zero. */
    fun left(now: Long): Long = if (ringing) 0L else endsAt?.let { (it - now).coerceAtLeast(0L) } ?: leftMillis

    /** How much of it has gone, 0 to 1. */
    fun progress(now: Long): Float =
        if (totalMillis <= 0L) 1f else (1f - left(now).toFloat() / totalMillis).coerceIn(0f, 1f)
}

/** Where the timers are kept, so that they survive the process. */
interface TimerStore {
    var timers: List<AppTimer>
}

/**
 * In the app's own preferences, one line per timer: `id|total|endsAt|left|ringing|createdAt|label`. The label is last,
 * so a `|` in it stays its own.
 */
class PrefsTimerStore(context: Context) : TimerStore {
    private val prefs = context.getSharedPreferences("timers", Context.MODE_PRIVATE)

    override var timers: List<AppTimer>
        get() = prefs.getString(KEY, null).orEmpty().lines().mapNotNull(::decode)
        set(value) {
            prefs.edit().apply {
                if (value.isEmpty()) remove(KEY) else putString(KEY, value.joinToString("\n", transform = ::encode))
            }.apply()
        }

    private companion object {
        const val KEY = "timers"

        fun encode(t: AppTimer): String = listOf(
            t.id,
            t.totalMillis,
            t.endsAt ?: "",
            t.leftMillis,
            if (t.ringing) 1 else 0,
            t.createdAt,
            t.label?.replace('\n', ' ').orEmpty(),
        ).joinToString("|")

        fun decode(line: String): AppTimer? {
            val parts = line.split('|', limit = 7)
            if (parts.size < 7) return null
            return AppTimer(
                id = parts[0],
                totalMillis = parts[1].toLongOrNull() ?: return null,
                endsAt = parts[2].toLongOrNull(),
                leftMillis = parts[3].toLongOrNull() ?: 0L,
                ringing = parts[4] == "1",
                createdAt = parts[5].toLongOrNull() ?: 0L,
                label = parts[6].ifEmpty { null },
            )
        }
    }
}

/** The alarm that rings a timer at its end, on time even with the phone asleep. */
interface TimerAlarms {
    fun arm(id: String, at: Long)

    fun cancel(id: String)
}

/** A timer's notification: running, paused or ringing. */
interface TimerDisplay {
    fun show(timer: AppTimer)

    fun hide(id: String)
}

/**
 * The assistant's own timers, several at once, each with a name and its own notification (docs/design/screens.md §16).
 * A timer set in the clock app stays there; which of them gets "טיימר ל-10 דקות" is a default (§12).
 */
class Timers(
    private val store: TimerStore,
    private val clock: Clock,
    private val display: TimerDisplay,
    private val alarms: TimerAlarms,
) {
    private val current = MutableStateFlow(store.timers)

    /** The timers, oldest first, for the screen. */
    val timers: StateFlow<List<AppTimer>> = current.asStateFlow()

    /** Starts a timer of [millis], named [label]. */
    @Synchronized
    fun start(millis: Long, label: String? = null): AppTimer {
        val now = clock.millis()
        val timer = AppTimer(
            id = UUID.randomUUID().toString(),
            label = label?.trim()?.ifEmpty { null },
            totalMillis = millis,
            endsAt = now + millis,
            leftMillis = millis,
            createdAt = now,
        )
        save(current.value + timer)
        alarms.arm(timer.id, timer.endsAt!!)
        display.show(timer)
        return timer
    }

    @Synchronized
    fun pause(id: String) = change(id) { t ->
        if (!t.running) return@change t
        alarms.cancel(id)
        t.copy(endsAt = null, leftMillis = t.left(clock.millis()))
    }

    @Synchronized
    fun resume(id: String) = change(id) { t ->
        if (t.endsAt != null || t.ringing) return@change t
        val endsAt = clock.millis() + t.leftMillis
        alarms.arm(id, endsAt)
        t.copy(endsAt = endsAt)
    }

    /** "עוד דקה": a minute more. A timer that is ringing starts again for a minute. */
    @Synchronized
    fun addMinute(id: String) = change(id) { t ->
        val now = clock.millis()
        when {
            t.ringing -> AppTimer(t.id, t.label, MINUTE, now + MINUTE, MINUTE, createdAt = t.createdAt)
            t.endsAt != null -> t.copy(totalMillis = t.totalMillis + MINUTE, endsAt = t.endsAt + MINUTE)
            else -> t.copy(totalMillis = t.totalMillis + MINUTE, leftMillis = t.leftMillis + MINUTE)
        }.also { updated -> updated.endsAt?.let { alarms.arm(id, it) } }
    }

    /** Ends it: "ביטול" while it runs, "עצירה" while it rings. */
    @Synchronized
    fun cancel(id: String) {
        if (current.value.none { it.id == id }) return
        alarms.cancel(id)
        save(current.value.filterNot { it.id == id })
        display.hide(id)
    }

    /** Its alarm went off: it rings until it is stopped. An alarm late or early by a second still counts. */
    @Synchronized
    fun ring(id: String) = change(id) { t ->
        val end = t.endsAt ?: return@change t
        if (end - clock.millis() > EARLY_MILLIS) {
            alarms.arm(id, end)
            t
        } else {
            t.copy(ringing = true)
        }
    }

    /**
     * After the process was stopped or the phone restarted: the alarms and notifications are gone, the timers are
     * kept. One that ended meanwhile rings now.
     */
    @Synchronized
    fun restore() {
        val now = clock.millis()
        val restored = store.timers.map { t ->
            val end = t.endsAt
            if (!t.ringing && end != null && end <= now) t.copy(ringing = true) else t
        }
        save(restored)
        restored.forEach { t ->
            if (t.running) alarms.arm(t.id, t.endsAt!!)
            display.show(t)
        }
    }

    private fun change(id: String, update: (AppTimer) -> AppTimer) {
        val timer = current.value.firstOrNull { it.id == id } ?: return
        val updated = update(timer)
        if (updated == timer) return
        save(current.value.map { if (it.id == id) updated else it })
        display.show(updated)
    }

    private fun save(timers: List<AppTimer>) {
        store.timers = timers
        current.value = timers
    }

    companion object {
        const val MINUTE = 60_000L
        private const val EARLY_MILLIS = 1_000L
    }
}
