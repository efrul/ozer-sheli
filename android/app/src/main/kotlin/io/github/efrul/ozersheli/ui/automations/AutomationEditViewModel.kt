package io.github.efrul.ozersheli.ui.automations

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.assist.sayText
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.AutomationEnd
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.ConditionNode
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

/**
 * A condition of "אם" (U43), with the values given to its params, how it says itself, and whether it holds now: true,
 * false, or null when it could not be checked ("אי אפשר לבדוק").
 */
@Immutable
data class ChosenCondition(
    val tool: AutomationTool,
    val args: Map<String, JsonElement> = emptyMap(),
    val text: String? = null,
    val holds: Boolean? = null,
    /** [holds] was asked for these values: an unchecked condition says nothing yet. */
    val checked: Boolean = false,
) {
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
    /** The conditions of the loaded packs, for "אם". */
    val conditionTools: List<AutomationTool> = emptyList(),
    val conditions: List<ChosenCondition> = emptyList(),
    /** What "ניסיון" of a step said, shown for a moment. */
    val tried: String? = null,
    val steps: List<DraftStep> = emptyList(),
    /** Why the last request in words was not added, or why saving failed. */
    val problem: String? = null,
    val saving: Boolean = false,
    /**
     * When the trigger ends, and which steps can be put back then (U42), or null when it has no end; "בסיום" shows only
     * with one.
     */
    val end: AutomationEnd? = null,
    /** "בסיום": [SavedAutomation.END_KEEP] or [SavedAutomation.END_RESTORE]. */
    val onEnd: String = SavedAutomation.END_KEEP,
    /** Saved: the editor closes. */
    val done: Boolean = false,
) {
    val canSave: Boolean
        get() = trigger?.complete == true && steps.isNotEmpty() && conditions.all { it.complete } && !saving
}

/**
 * The manual automation editor (U18, docs/design/screens.md §7 "עורך ידני"): "כאשר" from the triggers of the packs,
 * then their values, and "אז" from the app's switches or a request in words, understood as one step without running
 * it. Saving checks it as a request for an automation is checked ([io.github.efrul.ozersheli.engine.AssistantEngine.check])
 * and saves it through the automations' manager.
 */
class AutomationEditViewModel(private val graph: AppGraph, private val idea: String? = null) : ViewModel() {
    private val draft = MutableStateFlow(AutomationDraft())
    val state: StateFlow<AutomationDraft> = draft.asStateFlow()

    init {
        viewModelScope.launch {
            val tools = runCatching { graph.engine.automationTools() }.getOrDefault(emptyList())
            draft.update { d ->
                d.copy(
                    triggers = tools.filter { it.kind == AutomationTool.Kind.TRIGGER },
                    conditionTools = tools.filter { it.kind == AutomationTool.Kind.CONDITION },
                )
            }
            idea?.let { fill(it, tools) }
        }
    }

    /**
     * Fills the editor with [idea], a sentence understood as a request for an automation is (U44): its trigger with
     * its values, its conditions and its steps, each said as the editor says them. A part this editor cannot show
     * (a trigger not among the packs' own) leaves it as it was.
     */
    private suspend fun fill(idea: String, tools: List<AutomationTool>) {
        val parts = runCatching { graph.engine.draft(idea) }.getOrNull() ?: return
        val trigger = parts.trigger?.let { call ->
            tools.firstOrNull { it.id == call.call }?.let { ChosenTrigger(it, call.args) }
        } ?: return
        val conditions = parts.conditions.mapNotNull { call ->
            tools.firstOrNull { it.id == call.call }?.let { ChosenCondition(it, call.args) }
        }
        draft.update { d ->
            d.copy(
                trigger = trigger,
                conditions = conditions,
                steps = renumber(parts.steps.map { DraftStep(it.step, it.summary) }),
            )
        }
        describe()
        checkConditions()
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
        findEnd()
    }

    /** Whether the trigger has an end, and what of the steps can be put back then (U42, the run side's [AutomationEnd]). */
    private suspend fun findEnd() {
        val d = draft.value
        val trigger = d.trigger?.takeIf { it.complete }
        val plan = trigger?.let {
            Plan(steps = d.steps.map { s -> s.step }, kind = PlanKind.AUTOMATION, trigger = it.call())
        }
        val end = plan?.let { runCatching { graph.automationManager.end(it) }.getOrNull() }
        draft.update { now ->
            if (now.trigger != d.trigger || now.steps != d.steps) return@update now
            now.copy(end = end, onEnd = if (end == null) SavedAutomation.END_KEEP else now.onEnd)
        }
    }

    /** "בסיום": keep what the steps did, or put it back when the trigger ends. */
    fun setOnEnd(onEnd: String) = draft.update { it.copy(onEnd = onEnd) }

    /** "אם" took [tool]: it is checked now, once it has the values it needs. */
    fun addCondition(tool: AutomationTool) {
        draft.update { it.copy(conditions = it.conditions + ChosenCondition(tool), problem = null) }
        viewModelScope.launch { checkConditions() }
    }

    fun setConditionValue(index: Int, param: String, value: JsonElement?) {
        draft.update { d ->
            val condition = d.conditions.getOrNull(index) ?: return@update d
            val args = if (value == null) condition.args - param else condition.args + (param to value)
            val changed = condition.copy(args = args, text = null, holds = null, checked = false)
            d.copy(conditions = d.conditions.mapIndexed { i, c -> if (i == index) changed else c })
        }
        viewModelScope.launch { checkConditions() }
    }

    fun removeCondition(index: Int) = draft.update { d ->
        d.copy(conditions = d.conditions.filterIndexed { i, _ -> i != index })
    }

    /**
     * Says each complete condition as it says itself, and whether it holds now (U43), with the engine's dry run of the
     * condition alone: a plan without steps whose only condition it is.
     */
    private suspend fun checkConditions() {
        draft.value.conditions.forEachIndexed { index, condition ->
            if (!condition.complete || condition.checked) return@forEachIndexed
            val call = condition.call()
            val text = runCatching { graph.engine.describe(call) }.getOrNull()
            val holds = runCatching {
                graph.engine.holds(Plan(steps = emptyList(), conditions = ConditionNode.Call(call)))
            }.getOrNull()
            draft.update { d ->
                val now = d.conditions.getOrNull(index)
                if (now?.call() != call) return@update d
                val updated = now.copy(text = text, holds = holds, checked = true)
                d.copy(conditions = d.conditions.mapIndexed { i, c -> if (i == index) updated else c })
            }
        }
    }

    /** "ניסיון" of a step: runs it now, without saving anything, as a request does, and keeps what it said. */
    fun tryStep(index: Int) {
        val step = draft.value.steps.getOrNull(index) ?: return
        viewModelScope.launch {
            val plan = Plan(steps = listOf(step.step))
            val said = runCatching { graph.engine.run(plan, step.summary) }.getOrNull()?.sayText()
            draft.update { it.copy(tried = said) }
        }
    }

    fun clearTried() = draft.update { it.copy(tried = null) }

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

    private fun add(step: DraftStep) {
        // Steps are named s1, s2, … in their order, as the engine names them.
        draft.update { d -> d.copy(steps = renumber(d.steps + step), problem = null) }
        viewModelScope.launch { findEnd() }
    }

    fun removeStep(index: Int) {
        draft.update { d -> d.copy(steps = renumber(d.steps.filterIndexed { i, _ -> i != index })) }
        viewModelScope.launch { findEnd() }
    }

    fun clearProblem() = draft.update { it.copy(problem = null) }

    /** Checks it as the engine checks a request for an automation, and saves it; or says why it cannot. */
    fun save(failed: String) {
        val d = draft.value
        val trigger = d.trigger?.takeIf { d.canSave } ?: return
        draft.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch {
            val conditions = d.conditions.map { ConditionNode.Call(it.call()) }
            val plan = Plan(
                steps = d.steps.map { it.step },
                kind = PlanKind.AUTOMATION,
                trigger = trigger.call(),
                conditions = conditions.singleOrNull() ?: conditions.takeIf {
                    it.isNotEmpty()
                }?.let(ConditionNode::All),
            )
            val checked = runCatching { graph.engine.check(plan, d.steps.map { it.summary }) }.getOrNull()
            when (checked) {
                is AutomationCheck.Ok -> {
                    val saved = runCatching {
                        graph.automationManager.save(checked.plan, checked.text) && keepOnEnd(d)
                    }.getOrDefault(false)
                    draft.update { if (saved) it.copy(done = true) else it.copy(saving = false, problem = failed) }
                }

                is AutomationCheck.Failed -> draft.update { it.copy(saving = false, problem = checked.say) }

                null -> draft.update { it.copy(saving = false, problem = failed) }
            }
        }
    }

    /**
     * "בסיום" of the automation just saved (U42): the newest, since saving gives no id back. Keeping is the default,
     * so only "להחזיר למה שהיה" is set.
     */
    private suspend fun keepOnEnd(d: AutomationDraft): Boolean {
        if (d.end == null || d.onEnd == SavedAutomation.END_KEEP) return true
        val saved = graph.automations.all().maxByOrNull { it.createdAt } ?: return false
        return graph.automationManager.setOnEnd(saved.id, d.onEnd) != null
    }

    private fun renumber(steps: List<DraftStep>): List<DraftStep> =
        steps.mapIndexed { i, s -> s.copy(step = s.step.copy(id = "s${i + 1}")) }
}
