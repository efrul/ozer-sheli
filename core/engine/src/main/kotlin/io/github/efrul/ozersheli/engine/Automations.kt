package io.github.efrul.ozersheli.engine

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException

/*
 * Saved automations (docs/platform/automation.md): what the core decides when one is armed and when its trigger fires.
 * The app keeps them in Room, arms time triggers with AlarmManager and watches the rest (battery, places, Bluetooth);
 * the rules about what runs and what is recorded are here, the same in the app, the CLI and the JVM tests.
 */

/**
 * A saved automation: a confirmed `kind: automation` [plan] and its state. [runs] counts the times its steps ran (its
 * conditions held), which `options.repeat` limits; [lastRun] is when they last ran, which starts the cooldown.
 */
data class Automation(
    val id: String,
    val plan: Plan,
    val enabled: Boolean = true,
    val runs: Int = 0,
    val lastRun: Instant? = null,
)

/** What happened when an automation's trigger fired. [key] is how the run history stores it. */
enum class FireOutcome(val key: String) {
    /** The steps ran and succeeded. */
    RAN("ran"),

    /** The steps ran and one of them failed. */
    FAILED("failed"),

    /** The conditions held, and the user is asked before any step runs ("לשאול קודם"). This is counted as a run. */
    ASKED("asked"),

    /** The conditions did not hold, so no step ran. This is not counted as a run. */
    CONDITIONS_NOT_MET("conditions_not_met"),

    /**
     * A condition could not be checked (a permission was taken away, the device did not say), so no step ran. This is
     * not counted as a run, and the user is told: the automation keeps failing until it is fixed.
     */
    CONDITIONS_FAILED("conditions_failed"),

    /** Every automation is paused ("השהה את כל האוטומציות"). */
    PAUSED("paused"),

    /** The automation is turned off. */
    DISABLED("disabled"),

    /** It ran less than its cooldown ago: a trigger that fires again and again runs it once. */
    COOLDOWN("cooldown"),

    /** It already ran as many times as `options.repeat` allows. */
    DONE("done"),

    /** Run by hand ("הרצה עכשיו", [AutomationRunner.runNow]), and the steps succeeded. Not counted as a run. */
    MANUAL("manual"),

    /** Run by hand, and one of the steps failed. Not counted as a run. */
    MANUAL_FAILED("manual_failed"),

    /** The trigger ended, and what the steps changed was put back ("בסיום: להחזיר למה שהיה"). Not counted as a run. */
    RESTORED("restored"),

    /** The trigger ended, and putting back what the steps changed failed for one of them. Not counted as a run. */
    RESTORE_FAILED("restore_failed"),
}

/**
 * When a trigger ends, and what of the steps can be put back then ("בסיום", docs/platform/automation.md §3.1):
 * [text] says when it ends ("כשמנתקים אוזניות"), [data] is the trigger's answer for its end, which the app matches
 * events against like the trigger's own, and the steps' ids are split into those that can be put back
 * ([restorable]: the torch, the volume, the ringer) and those that cannot ([notRestorable]: a message, opening an app).
 */
data class AutomationEnd(
    val text: String,
    val data: Map<String, Any?>,
    val restorable: List<String>,
    val notRestorable: List<String>,
)

/**
 * One entry of the run history (automation.md §6): when the trigger fired and with what data, what happened, every
 * step with its status and result, and the error of the step that failed.
 */
data class AutomationRun(
    val automationId: String,
    val firedAt: Instant,
    val outcome: FireOutcome,
    /** The trigger's data, which the steps read as `{trigger.…}`. */
    val trigger: Map<String, Any?> = emptyMap(),
    val steps: List<StepReport> = emptyList(),
    /** The combined `say` of the steps that ran, for a notification. */
    val say: String = "",
    val error: String? = null,
    /**
     * The steps after a long wait, for the app to keep and run then ([AutomationRunner.resume]), or all of them, when
     * the user is [FireOutcome.ASKED] about them.
     */
    val later: LaterSteps? = null,
)

/** The automation as it is after its trigger fired (runs, last run, turned off once done), and the history entry. */
data class Fired(val automation: Automation, val run: AutomationRun)

/**
 * A command ("כשאני אומר לילה טוב תכבו את הפנס"): an automation that waits for words said to the assistant instead of
 * an event on the phone. Its trigger answers `watch: said` ([NextFire.Event]) with the words, in every way they can be
 * said ([PHRASES]), and the app runs its steps when a request is one of them (`nlu.SaidPhrases`).
 */
object Commands {
    /** The `watch` of a command's trigger. */
    const val WATCH = "said"

    /** In its answer, the ways to say it, the first as the command's name. */
    const val PHRASES = "phrases"
}

/** When an automation's trigger fires next, as the trigger's tool answers. */
sealed interface NextFire {
    /**
     * A time trigger: arm an alarm at [at]. [text] says when the trigger fires ("כל יום ב-07:00"), and [data] is the
     * tool's whole answer, to pass to [AutomationRunner.fire] as the trigger's data.
     */
    data class At(val at: Instant, val text: String?, val data: Map<String, Any?>) : NextFire

    /**
     * A trigger the platform watches (the battery, Bluetooth, Wi-Fi): its tool answered `watch`, what to listen for,
     * instead of a time. [text] says when it fires ("כשהטלפון מתחבר לבלוטות' של הרכב"), and [data] is the tool's whole
     * answer, with the values the app matches the event against (`level`, `state`, `device`, `network`).
     */
    data class Event(val watch: String, val text: String?, val data: Map<String, Any?>) : NextFire

    /** Nothing to arm: the automation is off or done, the trigger does not fire again, or its tool failed. */
    data class Never(val reason: String) : NextFire
}

/**
 * Arms and runs saved automations through the same [invoker] and [runner] as the assistant.
 *
 * - [next] asks the trigger's tool when it fires next. A time trigger (`trigger.time.at`, `trigger.zmanim`) answers
 *   `at`; the app arms an exact alarm there, and asks again after the alarm fires, after boot and after a change of
 *   clock or time zone. A device trigger (`trigger.bluetooth`, `trigger.battery.below`) answers `watch`, what the app
 *   listens for, and the app runs the automation when that event comes.
 * - [fire] decides whether the automation runs: it must be on, not paused, under its `repeat` limit and out of its
 *   cooldown ([cooldown]). Then the plan runs without asking for
 *   confirmation (the user confirmed the automation when it was saved), and a run whose conditions held counts:
 *   after the last run `repeat` allows, the automation turns itself off.
 */
class AutomationRunner(
    private val invoker: ToolInvoker,
    private val runner: PlanRunner,
    private val fields: ValueFields = ValueFields(),
) {
    /** When [automation]'s trigger fires next after [now]. The trigger's tool runs as a dry run. */
    suspend fun next(automation: Automation, now: ZonedDateTime): NextFire {
        if (!automation.enabled) return NextFire.Never("off")
        if (!hasRunsLeft(automation)) return NextFire.Never("done")
        val trigger = automation.plan.trigger ?: return NextFire.Never("no trigger")
        val scope = Scope.of(emptyMap(), now.toLocalDateTime(), fields)
        val args = trigger.args.mapValues { (_, value) -> invoker.renderArg(value, scope) }
        val context = BuiltinContext(now.toLocalDateTime(), dryRun = true, now.zone, now.offset)
        val outcome = invoker.invoke(trigger.call, args, context)
        if (!outcome.ok) return NextFire.Never(outcome.error ?: outcome.missing?.toString() ?: "the trigger failed")
        val text = outcome.data["text"]?.let { Values.text(it) }
        val at = outcome.data["at"]?.let { Values.text(it) }
        if (at == null) {
            val watch = outcome.data["watch"]?.let { Values.text(it) }?.ifBlank { null }
                ?: return NextFire.Never("the trigger answered neither a time nor what to watch")
            return NextFire.Event(watch, text, outcome.data)
        }
        val instant =
            try {
                OffsetDateTime.parse(at).toInstant()
            } catch (_: DateTimeParseException) {
                return NextFire.Never("the trigger answered a time that does not read: '$at'")
            }
        return NextFire.At(instant, text, outcome.data)
    }

    /**
     * How [plan]'s trigger ends, or null when it has none: a time, a low battery, leaving or disconnecting, or no
     * trigger at all. The trigger's tool answers it as `end` ([NextFire]), and runs as a dry run.
     */
    suspend fun end(plan: Plan, now: ZonedDateTime): AutomationEnd? {
        val next = next(Automation("", plan.copy(options = plan.options.copy(repeat = RepeatOption.Always))), now)
        val data = when (next) {
            is NextFire.At -> next.data
            is NextFire.Event -> next.data
            is NextFire.Never -> return null
        }
        return endOf(data)?.let { (text, end) ->
            val (can, cannot) = plan.steps.partition { invoker.restorable(it.call) }
            AutomationEnd(text, end, can.map { it.id }, cannot.map { it.id })
        }
    }

    /**
     * Puts back what an automation's steps changed, now that its trigger ended: each [Restore] runs in the reverse of
     * the order they were made, without asking, and one that fails does not stop the rest. Returns a step report for
     * each, with the builtin's id as its id.
     */
    suspend fun putBack(automationId: String, restores: List<Restore>, now: ZonedDateTime): AutomationRun {
        val context = BuiltinContext(now.toLocalDateTime(), dryRun = false, now.zone, now.offset)
        val steps = restores.asReversed().map { restore ->
            val outcome = invoker.invoke(restore.builtin, restore.args, context)
            StepReport(
                id = restore.builtin,
                call = restore.builtin,
                status = if (outcome.ok) StepStatus.OK else StepStatus.FAILED,
                ranToolId = outcome.ranToolId,
                data = outcome.data,
                error = outcome.error,
            )
        }
        val failed = steps.firstOrNull { it.status == StepStatus.FAILED }
        val outcome = if (failed == null) FireOutcome.RESTORED else FireOutcome.RESTORE_FAILED
        return AutomationRun(automationId, now.toInstant(), outcome, steps = steps, error = failed?.error)
    }

    /**
     * [automation]'s trigger fired at [firedAt] with [trigger] data ([NextFire.At.data] for a time trigger). Runs the
     * plan when the rules above allow, with [firedAt] as `now`; [paused] is the "pause all automations" switch.
     *
     * With [ask] the steps do not run: when the conditions hold the outcome is [FireOutcome.ASKED], with the steps in
     * [AutomationRun.later], for [resume] to run once the user approves. Being asked is what is counted and what starts
     * the cooldown, so that nobody is asked about the same thing again and again.
     */
    suspend fun fire(
        automation: Automation,
        firedAt: ZonedDateTime,
        trigger: Map<String, Any?> = emptyMap(),
        paused: Boolean = false,
        ask: Boolean = false,
    ): Fired {
        val at = firedAt.toInstant()
        fun skipped(outcome: FireOutcome) = Fired(automation, AutomationRun(automation.id, at, outcome, trigger))
        val lastRun = automation.lastRun
        when {
            !automation.enabled -> return skipped(FireOutcome.DISABLED)

            paused -> return skipped(FireOutcome.PAUSED)

            !hasRunsLeft(automation) -> return skipped(FireOutcome.DONE)

            lastRun != null && at.isBefore(lastRun.plus(cooldown(automation.plan, trigger))) ->
                return skipped(FireOutcome.COOLDOWN)
        }
        val context = BuiltinContext(firedAt.toLocalDateTime(), dryRun = false, firedAt.zone, firedAt.offset)
        val report = runner.run(automation.plan, context, trigger, ask)
        val fired = fired(automation, at, trigger, report)
        return if (ask && report.conditionsMet) fired.copy(run = fired.run.copy(outcome = FireOutcome.ASKED)) else fired
    }

    /**
     * How long after a run [plan] does not run again: its own `options.cooldown`, or the one its trigger's answer asks
     * for ([trigger]'s `cooldown`: each message is an event, also two in one minute), or [DEFAULT_COOLDOWN]. The
     * trigger's is not for a plan with a step that is always confirmed by itself, such as one that answers a message: two
     * phones that answer each other would not stop.
     */
    private fun cooldown(plan: Plan, trigger: Map<String, Any?>): Duration {
        val own = duration(plan.options.cooldown)
        if (own != null || plan.steps.any { invoker.confirmsAlways(it.call) }) return own ?: DEFAULT_COOLDOWN
        return duration(trigger["cooldown"]?.toString()) ?: DEFAULT_COOLDOWN
    }

    /**
     * Runs [automation]'s steps now, by hand ("הרצה עכשיו", docs/design/screens.md §7): without waiting for its trigger
     * and without checking its conditions, whether it is on or off, paused, done or in its cooldown, so the user can
     * see what it does. It is not counted as a run: its `repeat` and cooldown stay as they were. The steps read
     * `{trigger.…}` from [trigger], the trigger's last answer when the app has one.
     */
    suspend fun runNow(
        automation: Automation,
        now: ZonedDateTime,
        trigger: Map<String, Any?> = emptyMap(),
    ): AutomationRun {
        val context = BuiltinContext(now.toLocalDateTime(), dryRun = false, now.zone, now.offset)
        val report = runner.run(automation.plan.copy(trigger = null, conditions = null), context, trigger)
        val outcome = if (report.ok) FireOutcome.MANUAL else FireOutcome.MANUAL_FAILED
        return AutomationRun(
            automation.id,
            now.toInstant(),
            outcome,
            trigger,
            report.steps,
            report.say,
            report.error,
            report.later,
        )
    }

    /**
     * Runs what was left of a run after a long wait ([AutomationRun.later], [RunReport.later]), now that its time has
     * come. It is the same run going on, so it is not counted again and no rule is checked; the entry is of its own.
     * [automationId] is blank for steps that a request asked for. The steps that the user was asked about and approved
     * ([FireOutcome.ASKED]) run by it too.
     */
    suspend fun resume(automationId: String, later: LaterSteps, now: ZonedDateTime): AutomationRun {
        val context = BuiltinContext(now.toLocalDateTime(), dryRun = false, now.zone, now.offset)
        val report = runner.resume(later, context)
        val outcome = if (report.ok) FireOutcome.RAN else FireOutcome.FAILED
        return AutomationRun(
            automationId,
            now.toInstant(),
            outcome,
            later.trigger.orEmpty(),
            report.steps,
            report.say,
            report.error,
            report.later,
        )
    }

    companion object {
        /** In a trigger's answer: values that are saved in the automation with those it has, for each later time. */
        const val KEEP = "keep"

        /**
         * [plan] with what its trigger, which answered [data], asks to [KEEP]: the day that "כל שבועיים" is counted from.
         */
        fun keep(plan: Plan, data: Map<String, Any?>): Plan {
            val trigger = plan.trigger ?: return plan
            val kept = (data[KEEP] as? Map<*, *>)?.entries?.associate { (name, value) ->
                name.toString() to Values.toJson(value)
            }
            return if (kept.isNullOrEmpty()) plan else plan.copy(trigger = trigger.copy(args = trigger.args + kept))
        }

        /**
         * [automation] after its plan ran at [at] with [report], and the entry of its history. Only a run whose
         * conditions held counts, and the last one that its `repeat` allows turns it off. [fire] ends with it, and so
         * does a command ([Commands]), whose steps run as the request that said it.
         */
        fun fired(automation: Automation, at: Instant, trigger: Map<String, Any?>, report: RunReport): Fired {
            fun run(outcome: FireOutcome) = AutomationRun(
                automation.id,
                at,
                outcome,
                trigger,
                report.steps,
                report.say,
                report.error,
                report.later,
            )
            if (!report.conditionsMet) {
                val outcome = if (report.ok) FireOutcome.CONDITIONS_NOT_MET else FireOutcome.CONDITIONS_FAILED
                return Fired(automation, run(outcome))
            }
            val counted = automation.copy(runs = automation.runs + 1, lastRun = at)
            val outcome = if (report.ok) FireOutcome.RAN else FireOutcome.FAILED
            return Fired(counted.copy(enabled = hasRunsLeft(counted)), run(outcome))
        }

        /**
         * The `end` of a trigger's answer ([NextFire] data) and its text, or null when the trigger has no end. A trigger
         * whose `end` is a value for the steps (the hour that an event ends at) answers it as `ends`.
         */
        fun endOf(answer: Map<String, Any?>): Pair<String, Map<String, Any?>>? {
            @Suppress("UNCHECKED_CAST")
            val end = (answer["end"] as? Map<String, Any?>) ?: (answer["ends"] as? Map<String, Any?>) ?: return null
            val text = end["text"]?.let { Values.text(it) }?.ifBlank { null } ?: return null
            return text to end
        }

        /** The cooldown of a plan without `options.cooldown`, on a trigger that asks for none (automation.md §6). */
        val DEFAULT_COOLDOWN: Duration = Duration.ofMinutes(1)

        private fun duration(text: String?): Duration? = try {
            text?.let(Duration::parse)
        } catch (_: DateTimeParseException) {
            null
        }

        /** False once [automation] ran as many times as its `repeat` allows: once, `{times: n}`, or never for always. */
        fun hasRunsLeft(automation: Automation): Boolean = when (val repeat = automation.plan.options.repeat) {
            RepeatOption.Once -> automation.runs < 1
            RepeatOption.Always -> true
            is RepeatOption.Times -> automation.runs < repeat.times
        }
    }
}
