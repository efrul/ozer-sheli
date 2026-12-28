package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.ToolInvoker
import io.github.efrul.ozersheli.engine.Values
import java.time.Duration

/**
 * `steps.wait { duration, until }`: the steps after this one come only after `duration`, up to [MAX], or at `until`, up to
 * [MAX_UNTIL] from now (ADR-0027). The plan's runner does the waiting: up to [ToolInvoker.WAIT_IN_PLACE] in place, and a
 * longer one is kept by the app, which runs the steps that are left then. Answers `seconds`, `long` (whether it is kept)
 * and `text`: "ההמשך בעוד 5 דקות." for a long one, "בעוד 5 דקות הכול יחזור למה שהיה." when that is what comes next, and
 * nothing for a short one.
 */
class StepsWait : Builtin {
    override val id: String = "steps.wait"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val until = Args.text(args, "until")?.let {
            Values.parseDateTime(it) ?: throw ArgumentException("'until' is not a time: '$it'")
        }
        val pause = when {
            until != null -> Duration.between(context.zoned, until.atZone(context.zone))
            else -> Duration.ofSeconds(TriggerArgs.seconds(args, "duration"))
        }
        if (pause < SHORTEST || pause > (if (until == null) MAX else MAX_UNTIL)) {
            throw ArgumentException("a wait is from a second to a day, or until a time of the coming week, not $pause")
        }
        val long = pause > ToolInvoker.WAIT_IN_PLACE
        val at = when {
            until == null -> "בעוד ${HebrewText.duration(pause.seconds)}"
            pause <= MAX -> "ב-${Values.hm(until.toLocalTime())}"
            else -> HebrewText.dateTime(until, context.now)
        }
        BuiltinResult(
            data = mapOf(
                "seconds" to pause.seconds,
                "long" to long,
                "text" to when {
                    !long -> ""
                    context.next == RESTORE -> "$at הכול יחזור למה שהיה."
                    else -> "ההמשך $at."
                },
            ),
            pause = pause,
        )
    }

    companion object {
        private val SHORTEST: Duration = Duration.ofSeconds(1)
        val MAX: Duration = Duration.ofDays(1)

        /** "עד צאת השבת", said the day before it comes in. */
        val MAX_UNTIL: Duration = Duration.ofDays(7)
        private const val RESTORE = "steps.restore"
    }
}
