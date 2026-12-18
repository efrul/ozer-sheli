package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.stopwatch.Stopwatch

/** "5 דקות ו-12 שניות": how long the stopwatch ran, in whole seconds, as the assistant says it. */
private fun spoken(elapsedMillis: Long): String = HebrewText.duration(elapsedMillis / 1000)

/**
 * `stopwatch.start` → `started` (false when it was running already), `seconds` and `text` ("הפעלתי סטופר.", or
 * "הסטופר כבר פועל: 3 דקות."). Undo of a start stops it as if it never ran.
 */
class StopwatchStart(private val stopwatch: Stopwatch) : Builtin {
    override val id = "stopwatch.start"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (context.dryRun) return BuiltinResult(data = mapOf("started" to true, "seconds" to 0L, "text" to STARTED))
        if (!stopwatch.start()) {
            val elapsed = stopwatch.elapsedMillis() ?: 0L
            return BuiltinResult(
                data = mapOf(
                    "started" to false,
                    "seconds" to elapsed / 1000,
                    "text" to "הסטופר כבר פועל: ${spoken(elapsed)}.",
                ),
            )
        }
        return BuiltinResult(
            data = mapOf("started" to true, "seconds" to 0L, "text" to STARTED),
            undo = { stopwatch.cancel() },
        )
    }

    private companion object {
        const val STARTED = "הפעלתי סטופר."
    }
}

/**
 * `stopwatch.stop` → `stopped`, `seconds`, `clock` ("05:12") and `text` ("עצרתי את הסטופר: 5 דקות ו-12 שניות.", or
 * "הסטופר לא פועל." when there was nothing to stop). Undo runs it on from its first start.
 */
class StopwatchStop(private val stopwatch: Stopwatch) : Builtin {
    override val id = "stopwatch.stop"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val start = stopwatch.startedAt ?: return BuiltinResult(data = mapOf("stopped" to false, "text" to NOT_RUNNING))
        if (context.dryRun) return BuiltinResult(data = mapOf("stopped" to true))
        val elapsed = stopwatch.stop() ?: return BuiltinResult(data = mapOf("stopped" to false, "text" to NOT_RUNNING))
        return BuiltinResult(
            data = mapOf(
                "stopped" to true,
                "seconds" to elapsed / 1000,
                "clock" to Stopwatch.clockText(elapsed),
                "text" to "עצרתי את הסטופר: ${spoken(elapsed)}.",
            ),
            undo = { stopwatch.resume(start) },
        )
    }
}

/** `stopwatch.status` → `running`, `seconds`, `clock` and `text` ("הסטופר פועל: 3 דקות ו-12 שניות."). */
class StopwatchStatus(private val stopwatch: Stopwatch) : Builtin {
    override val id = "stopwatch.status"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val elapsed = stopwatch.elapsedMillis()
            ?: return BuiltinResult(data = mapOf("running" to false, "text" to NOT_RUNNING))
        return BuiltinResult(
            data = mapOf(
                "running" to true,
                "seconds" to elapsed / 1000,
                "clock" to Stopwatch.clockText(elapsed),
                "text" to "הסטופר פועל: ${spoken(elapsed)}.",
            ),
        )
    }
}

private const val NOT_RUNNING = "הסטופר לא פועל."
