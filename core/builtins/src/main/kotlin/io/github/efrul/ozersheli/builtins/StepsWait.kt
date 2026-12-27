package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.ToolInvoker
import java.time.Duration

/**
 * `steps.wait { duration }`: the steps after this one come only after `duration`, up to [MAX] (ADR-0027). The plan's
 * runner does the waiting: up to [ToolInvoker.WAIT_IN_PLACE] in place, and a longer one is kept by the app, which runs the
 * steps that are left then. Answers `seconds`, `long` (whether it is kept) and `text`: "ההמשך בעוד 5 דקות." for a long
 * one, and nothing for a short one.
 */
class StepsWait : Builtin {
    override val id: String = "steps.wait"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val pause = Duration.ofSeconds(TriggerArgs.seconds(args, "duration"))
        if (pause < SHORTEST || pause > MAX) throw ArgumentException("a wait is from a second to a day, not $pause")
        val long = pause > ToolInvoker.WAIT_IN_PLACE
        BuiltinResult(
            data = mapOf(
                "seconds" to pause.seconds,
                "long" to long,
                "text" to if (long) "ההמשך בעוד ${HebrewText.duration(pause.seconds)}." else "",
            ),
            pause = pause,
        )
    }

    companion object {
        private val SHORTEST: Duration = Duration.ofSeconds(1)
        val MAX: Duration = Duration.ofDays(1)
    }
}
