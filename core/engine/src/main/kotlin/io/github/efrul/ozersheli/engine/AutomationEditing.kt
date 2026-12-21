package io.github.efrul.ozersheli.engine

/**
 * What the automation editor (U18, docs/design/screens.md §7 "עורך ידני") builds automations from: the triggers and
 * conditions of the loaded packs, so that a new one in a pack appears in the editor without code.
 */
data class AutomationTool(
    val id: String,
    val kind: Kind,
    /** The tool's name in its pack ("כשמחברים או מנתקים אוזניות"). */
    val name: String,
    /** The tool's icon name, for `OzerIcons.byName`, or null. */
    val icon: String?,
    val tags: List<String>,
    val params: List<AutomationParam>,
) {
    enum class Kind { TRIGGER, CONDITION }
}

/** One param of an [AutomationTool]: what the editor asks for after the tool is chosen. */
data class AutomationParam(
    val name: String,
    /** The param's type as the pack writes it: `time`, `enum`, `weekdays`, `duration`, `percent`, `text`, … */
    val type: String,
    val required: Boolean,
    /** The pack's question for it ("באיזו שעה?"), or null. */
    val ask: String?,
    /** Ready answers from the pack ("07:00"). */
    val suggest: List<String>,
    /** For an `enum`: its values, each with a word to show. */
    val choices: List<Choice>,
) {
    data class Choice(val id: String, val label: String)
}

/** A request in words as one step of an automation, understood and not run ([AssistantEngine.step]). */
data class AutomationStep(val step: PlanStep, val summary: String)

/**
 * A request for an automation understood and not saved ([AssistantEngine.draft]): "כשמגיעים הביתה תדליק את הוויפי" as
 * its trigger, its conditions and its steps, for the editor to start from (U44, ideas).
 */
data class AutomationDraftParts(
    val trigger: PlanCall?,
    val conditions: List<PlanCall>,
    val steps: List<AutomationStep>,
)

/** Whether an automation built by hand can be saved ([AssistantEngine.check]). */
sealed interface AutomationCheck {
    /** It can: [plan] as it is saved (an event repeats), and [text] as its card says it. */
    data class Ok(val plan: Plan, val text: AutomationText) : AutomationCheck

    /** It cannot, as [say] says ("צריך לשמור קודם איפה הבית"). */
    data class Failed(val say: String) : AutomationCheck
}
