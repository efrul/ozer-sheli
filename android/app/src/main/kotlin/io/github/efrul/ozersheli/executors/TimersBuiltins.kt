package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.repo.HebrewText.normalize
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.stopwatch.AppTimer
import io.github.efrul.ozersheli.stopwatch.Timers
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime

/**
 * `timers.start`: `duration` in seconds, up to 30 days, and a name in `label` → `id`, `seconds`, `until` ("14:32") and
 * `text` ("הפעלתי טיימר ל-10 דקות."). The assistant's own timer: it needs no clock app, several run at once, and each
 * rings until it is stopped. Undo cancels it.
 */
class TimersStart(private val timers: Timers, private val clock: Clock) : Builtin {
    override val id = "timers.start"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val seconds = Args.long(args, "duration")?.takeIf { it in 1..MAX_SECONDS }
            ?: return BuiltinResult.fail("missing or bad duration")
        val label = Args.string(args, "label")
        val length = hebrewPrefix("ל", HebrewText.duration(seconds))
        val said = mapOf(
            "seconds" to seconds,
            "until" to clock.at(clock.millis() + seconds * 1000),
            "text" to if (label == null) "הפעלתי טיימר $length." else "הפעלתי את הטיימר \"$label\" $length.",
        )
        if (context.dryRun) return BuiltinResult(data = said)
        val timer = timers.start(seconds * 1000, label)
        return BuiltinResult(data = said + ("id" to timer.id), undo = { timers.cancel(timer.id) })
    }

    private companion object {
        const val MAX_SECONDS = 30 * 24 * 3600L
    }
}

/**
 * `timers.stop` ends the timers that ring, or else the one that runs. A `label` or a `duration` (seconds) names one of
 * several, the next to ring when more than one fits, and `which: all` is every one → `stopped` (how many) and `text`.
 * When it is not clear which one, nothing stops: `text` asks, and `items` are the timers ([rowOf]), each with the
 * request that ends it. Undo starts again, from where they were, the ones that had not ended yet.
 */
class TimersStop(private val timers: Timers, private val clock: Clock) : Builtin {
    override val id = "timers.stop"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val all = timers.timers.value
        if (all.isEmpty()) return none(NO_TIMER)
        val rows = if (all.size > 1) all.map { rowOf(it, clock) } else emptyList()
        val named = all.named(args)
        val chosen = when {
            Args.string(args, "which") == ALL -> all
            named != null -> listOfNotNull(named.minByOrNull { it.left(clock.millis()) })
            all.any { it.ringing } -> all.filter { it.ringing }
            all.size == 1 -> all
            else -> return none("יש ${all.size} טיימרים. איזה לבטל?", rows)
        }
        if (chosen.isEmpty()) return none(notFound(args), rows)
        if (!context.dryRun) chosen.forEach { timers.cancel(it.id) }
        val waiting = chosen.filterNot { it.ringing }
        return BuiltinResult(
            data = mapOf("stopped" to chosen.size, "text" to stopped(chosen)),
            undo = if (waiting.isEmpty()) null else suspend { waiting.forEach(timers::putBack) },
        )
    }

    private fun none(text: String, items: List<Map<String, Any?>> = emptyList()) =
        BuiltinResult(data = mapOf("stopped" to 0, "text" to text, "items" to items))

    private fun stopped(timers: List<AppTimer>): String {
        val verb = if (timers.any { it.ringing }) "עצרתי" else "ביטלתי"
        return if (timers.size == 1) "$verb את ${timers.single().spoken}." else "$verb ${timers.size} טיימרים."
    }

    private companion object {
        const val ALL = "all"
    }
}

/**
 * `timers.change`: `do` is `add` (with `by`, seconds more), `pause` or `resume`, of the timer that `label` names, or the
 * one it fits: the one that rings or runs, and to resume, the one that waits → `changed` (0 or 1), `until` and `text`.
 * With several and none named nothing changes, and `text` asks which. Undo puts the timer back as it was.
 */
class TimersChange(private val timers: Timers, private val clock: Clock) : Builtin {
    override val id = "timers.change"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val action = Args.string(args, "do")
        val by = Args.long(args, "by") ?: 0L
        if (action !in ACTIONS || (action == ADD && by !in 1..MAX_ADDED)) return BuiltinResult.fail("bad change")
        val all = timers.timers.value
        if (all.isEmpty()) return said(NO_TIMER)
        val named = all.named(mapOf("label" to args["label"]))
        if (named?.isEmpty() == true) return said(notFound(args))
        val fit = (named ?: all).filter {
            when (action) {
                PAUSE -> it.running
                RESUME -> !it.running && !it.ringing
                else -> true
            }
        }
        val before = fit.singleOrNull() ?: fit.singleOrNull { it.ringing } ?: return said(
            when {
                fit.isNotEmpty() -> "יש ${fit.size} טיימרים. איזה מהם?"
                action == PAUSE -> "אין טיימר שרץ עכשיו."
                else -> "אין טיימר מושהה."
            },
        )
        if (context.dryRun) return said(before.spoken, 1)
        when (action) {
            PAUSE -> timers.pause(before.id)
            RESUME -> timers.resume(before.id)
            else -> timers.add(before.id, by * MILLIS)
        }
        val after = timers.timers.value.firstOrNull { it.id == before.id } ?: return BuiltinResult.fail("timer gone")
        val until = after.endsAt?.let { clock.at(it) }
        val text = when (action) {
            PAUSE -> "השהיתי את ${after.spoken}. נשארו ${HebrewText.duration(after.leftMillis / MILLIS)}."

            RESUME -> "${after.spoken} ממשיך, ויצלצל ב-$until."

            else -> "הוספתי ${HebrewText.duration(by)} ל${after.spoken.removePrefix("ה")}" +
                (until?.let { ", והוא יצלצל ב-$it." } ?: ".")
        }
        return said(text, 1).copy(
            undo = {
                // One that was stopped since stays stopped.
                if (timers.timers.value.any { it.id == before.id }) {
                    timers.cancel(before.id)
                    timers.putBack(before)
                }
            },
        )
    }

    private fun said(text: String, changed: Int = 0) = BuiltinResult(data = mapOf("changed" to changed, "text" to text))

    private companion object {
        const val ADD = "add"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        val ACTIONS = setOf(ADD, PAUSE, RESUME)
        const val MILLIS = 1000L

        /** A day: more than that is another timer. */
        const val MAX_ADDED = 24 * 3600L
    }
}

/**
 * `timers.left` → `count`, `text` ("הטיימר יצלצל בעוד 4 דקות, ב-14:32."), and with several timers `items`, one for each
 * ([rowOf]), the next to ring first. `label` or `duration` (seconds) asks of one of them.
 */
class TimersLeft(private val timers: Timers, private val clock: Clock) : Builtin {
    override val id = "timers.left"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val now = clock.millis()
        val all = timers.timers.value.sortedWith(compareBy({ it.endsAt == null }, { it.left(now) }))
        if (all.isEmpty()) return BuiltinResult(data = mapOf("count" to 0, "text" to NO_TIMER))
        val asked = all.named(args) ?: all
        val items = if (all.size > 1) all.map { rowOf(it, clock) } else emptyList()
        val text = when (asked.size) {
            0 -> notFound(args)
            1 -> status(asked.single(), now)
            else -> "יש ${asked.size} טיימרים. ${status(asked.first(), now)}"
        }
        return BuiltinResult(
            data = mapOf("count" to asked.size, "text" to text, "items" to if (asked.size == 1) emptyList() else items),
        )
    }

    private fun status(timer: AppTimer, now: Long): String {
        val left = HebrewText.duration((timer.left(now) + ALMOST) / 1000)
        return when {
            timer.ringing -> "הזמן של ${timer.spoken} נגמר."
            timer.running -> "${timer.spoken} יצלצל בעוד $left, ב-${clock.at(timer.endsAt!!)}."
            else -> "${timer.spoken} מושהה על $left."
        }
    }

    private companion object {
        /** What is left is said in whole seconds, the one that has just begun with them. */
        const val ALMOST = 999L
    }
}

private const val NO_TIMER = "אין טיימר פעיל."

/** "הטיימר", or with its name: הטיימר "פסטה". */
private val AppTimer.spoken: String get() = if (label == null) "הטיימר" else "הטיימר \"$label\""

/** The timers a request names, by their name or by how long they were set for; null when it names none. */
private fun List<AppTimer>.named(args: Map<String, Any?>): List<AppTimer>? {
    val label = Args.string(args, "label")?.let(::normalize)
    val seconds = Args.long(args, "duration")
    if (label == null && seconds == null) return null
    return filter { timer ->
        val name = timer.label?.let(::normalize)
        // "הטיימר של הפסטה" is the one named "פסטה".
        val byName = label == null || (name != null && (label in name || name in label))
        byName && (seconds == null || timer.totalMillis == seconds * 1000)
    }
}

private fun notFound(args: Map<String, Any?>): String {
    val name = Args.string(args, "label")
        ?: return "לא מצאתי טיימר של ${HebrewText.duration(Args.long(args, "duration") ?: 0L)}."
    return "לא מצאתי טיימר בשם \"$name\"."
}

/**
 * A timer as a row of an answer: `name` ("פסטה", or "טיימר"), `detail` ("10 דקות, עד 14:32"), `left` ("עוד 4 דק׳"), and
 * `stop`, the request that ends it.
 */
private fun rowOf(timer: AppTimer, clock: Clock): Map<String, Any?> {
    val left = timer.left(clock.millis())
    val minutes = (left + Timers.MINUTE - 1) / Timers.MINUTE
    return mapOf(
        "name" to (timer.label ?: "טיימר"),
        "detail" to when {
            timer.ringing -> "${timer.length}, הזמן נגמר"
            timer.running -> "${timer.length}, עד ${clock.at(timer.endsAt!!)}"
            else -> "${timer.length}, מושהה"
        },
        "left" to when {
            timer.ringing -> null
            left < Timers.MINUTE -> "עוד ${(left + 999) / 1000} שנ׳"
            else -> "עוד $minutes דק׳"
        },
        "stop" to "לבטל את הטיימר ${timer.label?.let { "בשם $it" } ?: "של ${timer.length}"}",
    )
}

private fun Clock.at(millis: Long): String =
    HebrewDates.time(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone).toLocalTime())
