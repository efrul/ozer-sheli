package io.github.efrul.ozersheli.ui.automations

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.engine.PlanStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** The trigger chosen in "מה מפעיל?", with the values given to its params, and how it says itself when known. */
@Immutable
data class ChosenTrigger(
    val tool: AutomationTool,
    val args: Map<String, JsonElement> = emptyMap(),
    val text: String? = null,
) {
    /** Every required param has a value. */
    val complete: Boolean get() = tool.params.filter { it.required }.all { it.name in args }

    fun call(): PlanCall = PlanCall(tool.id, args)
}

/** A step of "אז", and how it is said on its block ("פנס: הדלקה"). */
@Immutable
data class DraftStep(val step: PlanStep, val summary: String)

/** An automation built by hand in the editor (U18), before it is saved. */
@Immutable
data class AutomationDraft(
    /** The triggers of the loaded packs, for "מה מפעיל?". */
    val triggers: List<AutomationTool> = emptyList(),
    val trigger: ChosenTrigger? = null,
    /** How each value of the chosen trigger's first choice says itself ("כשמחברים אוזניות"), by value. */
    val choiceTexts: Map<String, String> = emptyMap(),
    val steps: List<DraftStep> = emptyList(),
    /** Why the last request in words was not added, or why saving failed. */
    val problem: String? = null,
    val saving: Boolean = false,
    /** Saved: the editor closes. */
    val done: Boolean = false,
) {
    val canSave: Boolean get() = trigger?.complete == true && steps.isNotEmpty() && !saving
}

/**
 * The manual automation editor (U18, docs/design/screens.md §7 "עורך ידני"): "כאשר" from the triggers of the packs,
 * then their values, and "אז" from the app's switches or a request in words, understood as one step without running
 * it. Saving checks it as a request for an automation is checked ([io.github.efrul.ozersheli.engine.AssistantEngine.check])
 * and saves it through the automations' manager.
 */
class AutomationEditViewModel(private val graph: AppGraph) : ViewModel() {
    private val draft = MutableStateFlow(AutomationDraft())
    val state: StateFlow<AutomationDraft> = draft.asStateFlow()

    init {
        viewModelScope.launch {
            val triggers = runCatching { graph.engine.automationTools() }.getOrDefault(emptyList())
                .filter { it.kind == AutomationTool.Kind.TRIGGER }
            draft.update { it.copy(triggers = triggers) }
        }
    }

    /** "מה מפעיל?" chose [tool]: its values are asked next, and each value of its choice is said as the trigger says it. */
    fun chooseTrigger(tool: AutomationTool) {
        draft.update { it.copy(trigger = ChosenTrigger(tool), choiceTexts = emptyMap(), problem = null) }
        viewModelScope.launch {
            val first = tool.params.firstOrNull { it.choices.isNotEmpty() }
            val texts = first?.choices.orEmpty().mapNotNull { choice ->
                val call = PlanCall(tool.id, mapOf(first!!.name to JsonPrimitive(choice.id)))
                runCatching { graph.engine.describe(call) }.getOrNull()?.let { choice.id to it }
            }.toMap()
            draft.update { if (it.trigger?.tool?.id == tool.id) it.copy(choiceTexts = texts) else it }
            describe()
        }
    }

    /** A value for [param] of the chosen trigger; null takes it away. */
    fun setValue(param: String, value: JsonElement?) {
        draft.update { d ->
            val trigger = d.trigger ?: return@update d
            val args = if (value == null) trigger.args - param else trigger.args + (param to value)
            d.copy(trigger = trigger.copy(args = args, text = null), problem = null)
        }
        viewModelScope.launch { describe() }
    }

    private suspend fun describe() {
        val trigger = draft.value.trigger?.takeIf { it.complete } ?: return
        val text = runCatching { graph.engine.describe(trigger.call()) }.getOrNull()
        draft.update { d -> if (d.trigger == trigger) d.copy(trigger = trigger.copy(text = text)) else d }
    }

    /** "פנס", "וויפי": turns the switch [on] or off, as a step. */
    fun addSwitch(actionId: String, on: Boolean, said: String) {
        val action = ActionCatalog.find(actionId) ?: return
        val switch = (action.does as? ActionDoes.Toggle)?.switch ?: return
        val step = ActionPlans.toggle(switch, on = !on, label = action.label).steps.singleOrNull() ?: return
        add(DraftStep(step, "${action.label}: $said"))
    }

    /** A request in words as a step ("תשלח לאמא שיצאתי"), when it is understood as one; otherwise [problem] says so. */
    fun addRequest(text: String, notUnderstood: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val step = runCatching { graph.engine.step(text) }.getOrNull()
            if (step == null) {
                draft.update { it.copy(problem = notUnderstood) }
            } else {
                add(DraftStep(step.step, step.summary))
            }
        }
    }

    private fun add(step: DraftStep) = draft.update { d ->
        // Steps are named s1, s2, … in their order, as the engine names them.
        d.copy(steps = renumber(d.steps + step), problem = null)
    }

    fun removeStep(index: Int) = draft.update { d ->
        d.copy(steps = renumber(d.steps.filterIndexed { i, _ -> i != index }))
    }

    fun clearProblem() = draft.update { it.copy(problem = null) }

    /** Checks it as the engine checks a request for an automation, and saves it; or says why it cannot. */
    fun save(failed: String) {
        val d = draft.value
        val trigger = d.trigger?.takeIf { d.canSave } ?: return
        draft.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch {
            val plan = Plan(steps = d.steps.map { it.step }, kind = PlanKind.AUTOMATION, trigger = trigger.call())
            val checked = runCatching { graph.engine.check(plan, d.steps.map { it.summary }) }.getOrNull()
            when (checked) {
                is AutomationCheck.Ok -> {
                    val saved = runCatching {
                        graph.automationManager.save(checked.plan, checked.text)
                    }.getOrDefault(false)
                    draft.update { if (saved) it.copy(done = true) else it.copy(saving = false, problem = failed) }
                }

                is AutomationCheck.Failed -> draft.update { it.copy(saving = false, problem = checked.say) }

                null -> draft.update { it.copy(saving = false, problem = failed) }
            }
        }
    }

    private fun renumber(steps: List<DraftStep>): List<DraftStep> =
        steps.mapIndexed { i, s -> s.copy(step = s.step.copy(id = "s${i + 1}")) }
}
