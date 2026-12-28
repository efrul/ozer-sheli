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
    /** The conditions as the plan holds them: which are negated, and which are one or another. */
    val condition: ConditionNode? = null,
    /** Once, or every time the trigger comes ("כל יום"). */
    val repeat: RepeatOption = RepeatOption.Once,
    /** What it changes goes back when its trigger is over: "ותחזיר כשאני יוצא". */
    val putBack: Boolean = false,
    /** It asks each time before it runs: "תשאל אותי אם…". */
    val askFirst: Boolean = false,
)

/**
 * What a trigger, a condition or a step answers in a dry run ([AssistantEngine.preview]): whether it works as it is, its
 * answer ([data]: when a trigger fires next, the `permissions` it needs), and why it does not in Hebrew ([say]).
 */
data class CallPreview(val ok: Boolean, val data: Map<String, Any?> = emptyMap(), val say: String? = null)

/** Whether an automation built by hand can be saved ([AssistantEngine.check]). */
sealed interface AutomationCheck {
    /**
     * It can: [plan] as it is saved (an event repeats), and [text] as its card says it. [permissions] are those its
     * trigger and conditions need and the phone has not given: until then it does not fire.
     */
    data class Ok(val plan: Plan, val text: AutomationText, val permissions: List<String> = emptyList()) :
        AutomationCheck

    /** It cannot, as [say] says ("צריך לשמור קודם איפה הבית"). */
    data class Failed(val say: String) : AutomationCheck
}
