package io.github.efrul.ozersheli.engine

import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/*
 * Contracts between the core and the platform. Spec: docs/skills-system/builtins.md, docs/skills-system/plan-ir.md.
 * - core:builtins implements pure [Builtin]s; android:app implements platform ones (notes, torch, contacts…).
 * - android:app implements [IntentLauncher] for `run.intent` tools.
 * - The app talks to the core only through [AssistantEngine].
 * Additive changes are fine; breaking changes need an ADR.
 */

/** A capability implemented in code and called by id from packs (`run.builtin`) or plan steps. */
interface Builtin {
    val id: String

    /** Android permissions the builtin needs; packs must declare them in `permissions`. */
    val permissions: Set<String> get() = emptySet()

    /**
     * Runs the builtin. [args] values are plain Kotlin values: String, Long, Double, Boolean, List, Map, or null.
     * Throwing is allowed; the runner turns exceptions into a failed step.
     */
    suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult
}

data class BuiltinContext(
    val now: LocalDateTime,
    /** Dry runs (CLI, tests, previews) must not change anything outside the process. */
    val dryRun: Boolean = false,
    /**
     * The time zone [now] is in: the device's. Builtins that answer with an instant (a trigger's next time for the
     * alarm, docs/platform/automation.md §3) need it; the rest read [now] as it is.
     */
    val zone: ZoneId = ZoneId.systemDefault(),
    /**
     * [now]'s offset from UTC, when the caller knows it. It matters only in the hour that repeats when daylight saving
     * time ends, where [now] alone could be either of two times an hour apart: a trigger asked in the second of them
     * must not answer a time in the first, which has passed.
     */
    val offset: ZoneOffset? = null,
    /**
     * The params of the tool that a kept answer filled ("ברירות מחדל", [ChoiceStore]) and the request did not say: what
     * the user usually means, and not what was asked for now.
     */
    val kept: Set<String> = emptySet(),
    /** Whether a [BuiltinResult.asks] is asked: the tool runs alone, for someone who is there to answer. */
    val mayAsk: Boolean = false,
    /**
     * What the trigger of the automation that runs answered, with the event it ran on ("from" and "message" of a
     * notification): what the steps read as `{trigger.…}`. Empty outside an automation.
     */
    val trigger: Map<String, Any?> = emptyMap(),
    /**
     * What the steps before this one in the same request said: "כמה זה 15 אחוז מ-320? תעתיקו את זה" is about that
     * answer, and not about the one before the request. Null in the first step.
     */
    val said: String? = null,
    /** What the steps of the plan before a long wait changed, for a step after it that puts it back. */
    val changed: List<Restore> = emptyList(),
    /** The tool of the step after this one, which a wait tells of ("הכול יחזור למה שהיה"); null in the last step. */
    val next: String? = null,
) {
    /** [now] in [zone], at [offset] in the hour that repeats; without [offset], the first of the two. */
    val zoned: ZonedDateTime get() = ZonedDateTime.ofLocal(now, zone, offset)
}

data class BuiltinResult(
    val ok: Boolean = true,
    /** Fields available to `say` templates and later steps as `{result.x}` / `{<step>.x}`. */
    val data: Map<String, Any?> = emptyMap(),
    /** Error text for logs; user-facing text comes from the tool's `say.he.fail`, or from [say]. */
    val error: String? = null,
    /**
     * What is said of a failure in place of the tool's `he.fail`, when that would not be true: it tells of an access
     * screen that was opened, and in an automation the screen could only be left in a notification.
     */
    val say: String? = null,
    /** Reverts the action ("בטל"), when possible. */
    val undo: (suspend () -> Unit)? = null,
    /**
     * What puts back the state this call changed, as a value that outlives the process: the builtin to call and its
     * arguments ("בסיום", docs/platform/automation.md §3.1). Only builtins that change a state of the phone (the torch,
     * the volume, the ringer) give it; null for the rest, and for a dry run.
     */
    val restore: Restore? = null,
    /**
     * The screen it opens waits for a tap on a notification ([LaunchResult.Waiting]). It is said in place of the
     * tool's own `say`, which would tell of a screen that is not there yet.
     */
    val waiting: Boolean = false,
    /**
     * A param of the tool that it cannot go on without, though the request does not have to say it ("שיר, אמן, אלבום או
     * תיקייה?"): it is asked, and the tool runs again with the answer. Only in a result that failed, and only when
     * [BuiltinContext.mayAsk].
     */
    val asks: String? = null,
    /**
     * The steps after this one come only after so long (`steps.wait`, ADR-0027): [PlanRunner] waits, or hands them on to
     * run later ([LaterSteps]).
     */
    val pause: Duration? = null,
    /** What the steps before this one changed is put back now (`steps.restore`), by whoever runs the plan. */
    val putsBack: Boolean = false,
) {
    companion object {
        fun fail(error: String): BuiltinResult = BuiltinResult(ok = false, error = error)
    }
}

/** A call that puts back a state: [builtin] with [args] ([BuiltinResult.restore]). */
data class Restore(val builtin: String, val args: Map<String, Any?>)

/** A typed intent extra (`run.intent.extras`). */
sealed interface ExtraValue {
    data class Str(val value: String) : ExtraValue
    data class IntV(val value: Int) : ExtraValue
    data class LongV(val value: Long) : ExtraValue
    data class Bool(val value: Boolean) : ExtraValue
    data class DoubleV(val value: Double) : ExtraValue
    data class StrList(val value: List<String>) : ExtraValue
    data class IntList(val value: List<Int>) : ExtraValue
}

enum class IntentTarget { ACTIVITY, BROADCAST, SERVICE }

/** An intent after all `{placeholders}` were rendered. */
data class ResolvedIntent(
    val action: String,
    val data: String? = null,
    val packageName: String? = null,
    /** `<package>/<class>`: one component, whatever its filters declare. */
    val component: String? = null,
    val type: String? = null,
    val categories: List<String> = emptyList(),
    val extras: Map<String, ExtraValue> = emptyMap(),
    val flags: List<String> = emptyList(),
    val target: IntentTarget = IntentTarget.ACTIVITY,
)

sealed interface LaunchResult {
    data object Launched : LaunchResult

    /**
     * The screen waits for a tap on a notification: Android does not let an app that nobody is looking at open one,
     * which is where an automation often runs (docs/platform/automation.md §9).
     */
    data object Waiting : LaunchResult

    /** No installed app handles the intent: the runner tries the tool's `fallback`. */
    data object NoHandler : LaunchResult

    data class Failed(val reason: String) : LaunchResult
}

interface IntentLauncher {
    suspend fun launch(intent: ResolvedIntent): LaunchResult

    /** Whether an app here takes [intent], without launching it: what cannot be opened is not offered ([Availability]). */
    fun handles(intent: ResolvedIntent): Boolean = true
}

/** How a request arrived. Voice requests may carry n-best alternatives. */
enum class InputSource { TYPED, VOICE, WIDGET, SHORTCUT, AUTOMATION }

data class Request(
    val text: String,
    /** Other speech hypotheses, best first (docs/platform/speech.md §5). */
    val alternatives: List<String> = emptyList(),
    val source: InputSource = InputSource.TYPED,
    val now: LocalDateTime? = null,
    /**
     * The one tool this request is for, when it was said after listening for that tool (an action that listens,
     * `Listen` in ADR-0019: "שיר", "חיוג", "הכתבה"). No other tool is considered, so a singer's name is not read as a
     * contact or an app. Null for an ordinary request.
     */
    val tool: String? = null,
)

/** A result card shown in the overlay or the home screen (ADR-0010: cards, not chat bubbles). */
data class ResultCard(
    val title: String,
    val body: String? = null,
    val toolId: String? = null,
    val icon: String? = null,
    val actions: List<String> = emptyList(),
    /** Something was done, and not only answered. */
    val done: Boolean = false,
    /**
     * What the tool found, by name, for a card that draws more of it than its words and rows (the ways of a trip). While
     * a tool that always asks waits ([Response.NeedsConfirmation]), what was said for each of its params.
     */
    val data: Map<String, Any?> = emptyMap(),
)

/**
 * An option of a "did you mean": [label] on its button, [toolId] the tool it is, and [text] the words of the request it
 * reads. A tap sends [text] with [Request.tool] = [toolId]; the label is never sent as a request (U54).
 */
data class Suggestion(val label: String, val toolId: String, val text: String)

/**
 * A follow-up chip under a result card (ADR-0010, pack-format.md §5.9): [label] on the chip; a tap sends [text] as a
 * request, or with [prefill] opens it in the keyboard to be finished. [toolId] and [icon] are those of the tool that
 * [text] is understood as.
 */
data class FollowUp(
    val label: String,
    val text: String,
    val prefill: Boolean = false,
    val toolId: String? = null,
    val icon: String? = null,
)

/**
 * One row of an answer (pack-format.md §5.10, docs/design/screens.md §18): a [badge] (a line number on a tile) or an
 * [icon], a [title], a [detail] under it and a [value] at its end. A tap sends [request], when there is one. An item that
 * the builtin gave a `call` has a button of its own, which sends [call]: the centre of a bus line at its stop.
 */
data class ResultRow(
    val title: String,
    val detail: String? = null,
    val value: String? = null,
    val badge: String? = null,
    val icon: String? = null,
    val request: String? = null,
    val call: String? = null,
)

sealed interface Response {
    /**
     * Done, with [followUps]: chips for what people often ask next (pack-format.md §5.9), and [rows]: the answer's
     * items, one a row, under the first line of [say] (§5.10). [ask] is the question that [say] ends with, about one of
     * them (§5.11).
     */
    data class Done(
        val say: String,
        val card: ResultCard? = null,
        val undoable: Boolean = false,
        val followUps: List<FollowUp> = emptyList(),
        val rows: List<ResultRow> = emptyList(),
        val ask: String? = null,
    ) : Response {
        /**
         * Whether this asks which of its [rows] was meant ("לאיזה נועם?", with a row for each contact that the name
         * fits), or whether to go on with one of them ([ask]: "לחייג לאחת מהן?"). What is said next may pick one, as a
         * tap on it does.
         */
        val asksWhich: Boolean
            get() = ask != null ||
                (rows.any { it.request != null } && say.firstOrNull { it in SENTENCE_ENDS } == '?')

        private companion object {
            const val SENTENCE_ENDS = ".!?\n"
        }
    }

    /**
     * Show a preview; call [AssistantEngine.confirm] with [token] to run it. It [saves] when what waits is an automation
     * or a command to save, which can be changed first ([AssistantEngine.toEdit]).
     */
    data class NeedsConfirmation(
        val summary: String,
        val card: ResultCard?,
        val token: String,
        val saves: Boolean = false,
    ) : Response

    /** A required parameter is missing; the next request answers [question]. */
    data class NeedsInput(val question: String, val param: String, val suggestions: List<String> = emptyList()) :
        Response

    data class DidYouMean(val options: List<Suggestion>) : Response
    data class NotUnderstood(val say: String) : Response

    /**
     * It did not work, for [reason]. Of several things [done] says those that were done before the one that failed; it is
     * the start of [say] too. With [undoable] they can be taken back, as before trying it all again.
     */
    data class Failed(
        val say: String,
        val reason: String? = null,
        val done: String? = null,
        val undoable: Boolean = false,
    ) : Response
}

interface AssistantEngine {
    suspend fun handle(request: Request): Response

    suspend fun confirm(token: String): Response

    /** Undo the last undoable action, if any. */
    suspend fun undo(): Response

    /**
     * Runs [plan] as an action (ADR-0019): a tile, a chip or a widget that does something without words. It takes the
     * path of an understood request: a tool that always asks first still asks ([Response.NeedsConfirmation]), an
     * undoable step can be undone, and [lastUnderstood] names it [label] for history. An open question is dropped.
     * [PlanOptions.confirm] of the plan can say otherwise: always ask, or never, for steps the user already approved
     * (a command). A step without a value that its tool cannot do without, "לשאול בכל פעם", is asked about first, as a
     * request is ([Response.NeedsInput]), and the next request answers it. [onRan] gets the report of the run once there is one, after the confirmation when it asks first.
     * Engines that run no plans answer [Response.Failed].
     */
    suspend fun run(plan: Plan, label: String, onRan: (suspend (RunReport) -> Unit)? = null): Response =
        Response.Failed("לא הצלחתי.", "no plans here")

    /**
     * Whether the conditions of [plan] hold now, with the tools of automations: "מתי להציג" of a personal action
     * (ADR-0019). True when it has none; null when one could not be checked (a permission was taken away), so that
     * nothing is shown on a guess. No step runs.
     */
    suspend fun holds(plan: Plan): Boolean? = null

    /** The triggers and conditions automations are built from by hand (U18); none for engines that run no plans. */
    suspend fun automationTools(): List<AutomationTool> = emptyList()

    /**
     * [text] understood as one step of an automation, without running it: its call and how it is said ("פנס (תדליק)").
     * Null when it is not one complete request, such as one that lacks a value or that could be read two ways. With
     * [open] it may lack values that are asked for when it runs ([questions]): "תשלחו הודעה לאמא".
     */
    suspend fun step(text: String, open: Boolean = false): AutomationStep? = null

    /** What [run] asks about [call] each time, since it was made without it: "מה לכתוב?". */
    suspend fun questions(call: PlanCall): List<String> = emptyList()

    /**
     * How a trigger or a condition [call] says itself ("כשמחברים אוזניות"), from a dry run; null when it cannot say
     * (a value is missing, a place was not saved).
     */
    suspend fun describe(call: PlanCall): String? = null

    /** What [call] of a trigger, a condition or a step answers in a dry run, which does nothing; null without tools. */
    suspend fun preview(call: PlanCall): CallPreview? = null

    /**
     * [text] understood as a whole automation ("כשמגיעים הביתה תדליק את הוויפי"), without saving or running it: what an
     * idea fills the editor with (U44). Null when it is not understood as one, or a part lacks a value.
     */
    suspend fun draft(text: String): AutomationDraftParts? = null

    /**
     * The automation or the command that waits to be saved under [token] ([Response.NeedsConfirmation.saves]), for the
     * editor to go on with it ("עריכה"). It is not asked about anymore, and a "כן" does not save it. Null when nothing
     * like it waits: it was answered, or too long ago.
     */
    suspend fun toEdit(token: String): AutomationDraftParts? = null

    /**
     * Whether [plan], an automation built by hand, can be saved, as a request for one is checked: its trigger and
     * conditions are asked as dry runs, and say why when they cannot be ("צריך לשמור קודם איפה הבית"). [steps] say its
     * steps, one each. A plan without a trigger is an action's, which may ask for what a step lacks. Nothing runs and
     * nothing is saved.
     */
    suspend fun check(plan: Plan, steps: List<String>): AutomationCheck = AutomationCheck.Failed("לא הצלחתי.")

    /**
     * Runs saved automations with this engine's tools ([AutomationRunner]): the app asks it when to arm an automation
     * and runs the automation when its trigger fires (docs/platform/automation.md). Null when this engine runs none.
     */
    suspend fun automations(): AutomationRunner? = null

    /**
     * How the request [handle] last answered was understood, for history and its export; null when it was not
     * understood, or was an answer to the assistant's own question.
     */
    fun lastUnderstood(): Understood? = null

    /**
     * What [handle] would do with [text] as a new request, for "בדיקת ההבנה" in the settings: nothing is done, asked or
     * remembered. Null when this engine reads nothing.
     */
    suspend fun meaning(text: String): Meaning? = null
}
