package io.github.efrul.ozersheli.actions

import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanFormatException
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanSource
import io.github.efrul.ozersheli.engine.PlanStep
import kotlinx.serialization.json.JsonPrimitive

/** The plans that actions run (ADR-0019): every run goes through `PlanRunner`, as a request would. */
object ActionPlans {
    /**
     * The plan that switches [switch] over from [on], its state now. A known state gives the direction, so the answer
     * and history say what was done ("כיביתי את הפנס"); an unknown one asks the tool to switch it over itself
     * (`torch.toggle`, `setting.toggle`), which reads it or opens its panel rather than guessing.
     */
    fun toggle(switch: Switch, on: Boolean?, label: String): Plan {
        val state = on?.let { if (it) "off" else "on" }
        val step = when (val setting = switch.setting) {
            null -> if (state == null) {
                PlanStep("s1", "torch.toggle")
            } else {
                PlanStep("s1", "torch.set", mapOf("state" to JsonPrimitive(state)))
            }

            else -> if (state == null) {
                PlanStep("s1", "setting.toggle", mapOf("setting" to JsonPrimitive(setting)))
            } else {
                PlanStep(
                    "s1",
                    "setting.switch",
                    mapOf("setting" to JsonPrimitive(setting), "state" to JsonPrimitive(state)),
                )
            }
        }
        return Plan(listOf(step), source = PlanSource(utterance = label))
    }

    /** "מתי להציג" as a plan with no steps, for `AssistantEngine.holds`; null for none, or one that does not read. */
    fun conditions(show: ShowWhen): Plan? {
        val condition = show.condition() ?: return null
        return parse("""{"ir": "${Plan.IR}", "steps": [], "conditions": $condition}""")
    }

    /** [json] as a plan, or null when it does not read (an action saved by a newer version). */
    fun parse(json: String): Plan? = try {
        PlanJson.parse(json)
    } catch (_: PlanFormatException) {
        null
    }
}
