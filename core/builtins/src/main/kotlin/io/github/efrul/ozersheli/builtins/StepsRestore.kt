package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/**
 * `steps.restore`: puts back what the steps before it changed, the ringer or the torch, also when a long wait came between
 * them (ADR-0027). The plan's runner does it, by what each step left to be put back by ([BuiltinResult.restore]); what was
 * changed by hand since stays as it is. Answers `text`: "החזרתי למה שהיה."
 */
class StepsRestore : Builtin {
    override val id: String = "steps.restore"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult =
        BuiltinResult(data = mapOf("text" to "החזרתי למה שהיה."), putsBack = true)
}
