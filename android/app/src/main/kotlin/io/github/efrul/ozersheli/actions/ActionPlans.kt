package io.github.efrul.ozersheli.actions

import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.engine.ConfirmOption
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanFormatException
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanOptions
import io.github.efrul.ozersheli.engine.PlanSource
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.ui.automations.AutomationPieces
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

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

    /**
     * The plan of a personal action with several [steps], each with how it is said; with [askFirst] it waits for an
     * approval. Its source keeps what was said, for a step that has no words of the app's own.
     */
    fun of(steps: List<Pair<PlanStep, String>>, askFirst: Boolean): Plan = Plan(
        steps = steps.map { it.first },
        options = PlanOptions(confirm = if (askFirst) ConfirmOption.ALWAYS else ConfirmOption.AUTO),
        source = PlanSource(utterance = AutomationPieces.joined(steps.map { it.second })),
    )

    /** How each step of [plan], one of [of]'s, was said; empty when that is not known. */
    fun said(plan: Plan): List<String> =
        plan.source?.utterance?.let(AutomationPieces::parted)?.takeIf { it.size == plan.steps.size }.orEmpty()

    /** What [plan] is about to do, to be approved; null for one that does not ask, and is known by its name. */
    fun about(plan: Plan): String? = plan.source?.utterance?.takeIf { plan.options.confirm == ConfirmOption.ALWAYS }

    /**
     * [step] as the switch that it switches, whose tile shows whether it is on; null for any other step.
     */
    fun switchOf(step: PlanStep): ActionDoes.Toggle? {
        val setting = step.args["setting"]?.jsonPrimitive?.contentOrNull
        val switch = when (step.call) {
            "torch.set", "torch.toggle" -> Switch.TORCH

            "setting.switch", "setting.toggle" -> Switch.entries.firstOrNull {
                it.setting != null &&
                    it.setting == setting
            }

            else -> null
        } ?: return null
        if (step.call.endsWith(".toggle")) return ActionDoes.Toggle(switch)
        return when (step.args["state"]?.jsonPrimitive?.contentOrNull) {
            "on" -> ActionDoes.Toggle(switch, set = true)
            "off" -> ActionDoes.Toggle(switch, set = false)
            else -> null
        }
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
