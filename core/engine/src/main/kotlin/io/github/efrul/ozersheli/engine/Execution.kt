package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import io.github.efrul.ozersheli.skills.ConfirmPolicy
import io.github.efrul.ozersheli.skills.ExtraSpec
import io.github.efrul.ozersheli.skills.ExtraType
import io.github.efrul.ozersheli.skills.IntentTargetKind
import io.github.efrul.ozersheli.skills.IntentTemplate
import io.github.efrul.ozersheli.skills.OnError
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.Requirements
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.StepSpec
import io.github.efrul.ozersheli.skills.Tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration

/** What the device offers: installed apps, granted permissions and the SDK level (`requires`, pack-format.md §5.6). */
interface CapabilityChecker {
    fun isInstalled(packageName: String): Boolean

    fun hasPermission(permission: String): Boolean

    /** `Build.VERSION.SDK_INT` on Android. */
    val sdkInt: Int
}

/** Everything is installed and granted: for the CLI, tests and previews. */
object AllCapabilities : CapabilityChecker {
    override fun isInstalled(packageName: String): Boolean = true

    override fun hasPermission(permission: String): Boolean = true

    override val sdkInt: Int = Int.MAX_VALUE
}

/** Why a tool cannot run on this device. [items] are package names, permissions, builtin ids or the minimum SDK. */
data class MissingCapability(val kind: Kind, val items: List<String>) {
    enum class Kind { APPS, ANY_APP, PERMISSIONS, SDK, BUILTINS }

    override fun toString(): String = "missing ${kind.name.lowercase()}: ${items.joinToString(", ")}"
}

/** The first unmet requirement of [requires], or null when the tool can run. */
fun CapabilityChecker.missing(requires: Requirements?, builtins: Set<String>): MissingCapability? {
    if (requires == null) return null
    val apps = requires.apps.filterNot { isInstalled(it) }
    if (apps.isNotEmpty()) return MissingCapability(MissingCapability.Kind.APPS, apps)
    if (requires.anyApp.isNotEmpty() && requires.anyApp.none { isInstalled(it) }) {
        return MissingCapability(MissingCapability.Kind.ANY_APP, requires.anyApp)
    }
    val permissions = requires.permissions.filterNot { hasPermission(it) }
    if (permissions.isNotEmpty()) return MissingCapability(MissingCapability.Kind.PERMISSIONS, permissions)
    val minSdk = requires.minSdk
    if (minSdk != null && sdkInt < minSdk) return MissingCapability(MissingCapability.Kind.SDK, listOf("$minSdk"))
    val absent = requires.builtins.filterNot { it in builtins }
    if (absent.isNotEmpty()) return MissingCapability(MissingCapability.Kind.BUILTINS, absent)
    return null
}

/**
 * Resolves entity params when a tool runs (pack-format.md §5.1): a place to `saved`, `where`, `lat` and `lon`; an app to
 * `package` and `label`; a user list to `id` and `name`. The app implements it from data on the device (saved places,
 * installed apps, lists), never from the network. Contacts are normally resolved by a pack step (`contacts.find`).
 */
fun interface EntityResolver {
    /**
     * Fields of the entity of [type] that [query] (the spoken text) names, or null when nothing matches. Fields the
     * plan already carries win over these. The entity is still said as [query] (`{x}`), and [EntityValue.WHERE] is what
     * `{x.query}` gives another app in its place. Exceptions count as no match.
     */
    suspend fun resolve(type: SlotType, query: String, context: BuiltinContext): Map<String, Any?>?
}

/** Watches what a run does: for dry runs (`ozer run`), logs and tests. */
interface InvocationListener {
    /** A builtin is about to run with [args]. */
    fun onBuiltin(id: String, args: Map<String, Any?>) {}

    /** [toolId] launches [intent]. */
    fun onIntent(toolId: String, intent: ResolvedIntent) {}

    /** [DefaultAssistantEngine] built [plan] for a request, before running, confirming or saving it. */
    fun onPlan(plan: Plan) {}
}

/** The result of calling one tool. */
data class ToolOutcome(
    /** The tool that was called. */
    val toolId: String,
    val ok: Boolean,
    /** The tool that did the work: [toolId], or the fallback that ran instead. */
    val ranToolId: String = toolId,
    /** Result fields (`{result.x}`, `{step.x}`). */
    val data: Map<String, Any?> = emptyMap(),
    val error: String? = null,
    val undo: (suspend () -> Unit)? = null,
    /** What puts back the states the tool changed, in the order they were changed ([BuiltinResult.restore]). */
    val restore: List<Restore> = emptyList(),
    /** The rendered `say` of the tool that ran (`he.fail` on failure), when it has one. */
    val say: String? = null,
    /** The rendered `followups` of the tool that ran, after a success; not yet checked against the recognizer. */
    val followUps: List<FollowUp> = emptyList(),
    /** The rendered `rows` of the tool that ran, after a success (pack-format.md §5.10). */
    val rows: List<ResultRow> = emptyList(),
    /** Its rendered `ask`, after a success (pack-format.md §5.11). */
    val ask: String? = null,
    val intents: List<ResolvedIntent> = emptyList(),
    /** Set when the tool (and its fallbacks) could not run on this device. */
    val missing: MissingCapability? = null,
    /** Steps of a `run.steps` tool. */
    val steps: List<StepReport> = emptyList(),
    /** Results of those steps by id and `as` name, for the tool's `say`. */
    val stepValues: Map<String, Any?> = emptyMap(),
    /** It worked, and the screen that it opens waits for a tap on a notification ([LaunchResult.Waiting]). */
    val waiting: Boolean = false,
    /** The param that it stopped to ask for ([BuiltinResult.asks]). */
    val asks: String? = null,
    /** The steps after it wait for so long ([BuiltinResult.pause]). */
    val pause: Duration? = null,
    /** It is the step that puts back what the steps before it changed ([BuiltinResult.putsBack]). */
    val putsBack: Boolean = false,
)

/** [LATER]: it comes after a wait, and runs then as a run of its own ([LaterSteps]). */
enum class StepStatus { OK, FAILED, SKIPPED, NOT_RUN, LATER }

/**
 * What is left of a plan after a `steps.wait` that is too long to wait for in place (ADR-0027): the [plan] of the steps
 * that are left, to run [after] so long with [PlanRunner.resume]. [values] are the results of the steps before the
 * wait, and [trigger] what the automation ran on, which the steps that are left still read; both are plain values that
 * [Values.toJson] keeps, so that the app can store them until then. [changed] is what puts back what the steps before the
 * wait changed, for a `steps.restore` after it.
 */
data class LaterSteps(
    val after: Duration,
    val plan: Plan,
    val values: Map<String, Any?> = emptyMap(),
    val trigger: Map<String, Any?>? = null,
    val changed: List<Restore> = emptyList(),
)

/** One step of a run: what was called, what happened and how long it took. */
data class StepReport(
    val id: String,
    val call: String,
    val status: StepStatus,
    val ranToolId: String? = null,
    /** Result fields as plain values. */
    val data: Map<String, Any?> = emptyMap(),
    val error: String? = null,
    val durationMillis: Long = 0,
    val undoable: Boolean = false,
    /** What puts back the states the step changed ([ToolOutcome.restore]), empty when it changed none or failed. */
    val restore: List<Restore> = emptyList(),
    val say: String? = null,
    val followUps: List<FollowUp> = emptyList(),
    val rows: List<ResultRow> = emptyList(),
    val ask: String? = null,
    val intents: List<ResolvedIntent> = emptyList(),
    /** Set when the step's tool could not run on this device. */
    val missing: MissingCapability? = null,
    /** The screen that the step opens waits for a tap on a notification ([ToolOutcome.waiting]). */
    val waiting: Boolean = false,
    /** The param that the step stopped to ask for ([ToolOutcome.asks]). */
    val asks: String? = null,
)

/** The result of running a plan (plan-ir.md §6). */
data class RunReport(
    val plan: Plan,
    val ok: Boolean,
    val steps: List<StepReport>,
    /**
     * False when the plan's `conditions` were not met, so no step ran. With [ok] false too, a condition could not be
     * checked: [error] says which and why, and [say] is its tool's `he.fail`, when it has one.
     */
    val conditionsMet: Boolean = true,
    /** The combined response text of the steps that ran. */
    val say: String = "",
    val error: String? = null,
    /** Reverts the whole run, last step first; null when nothing can be undone. */
    val undo: (suspend () -> Unit)? = null,
    /** The steps after a long wait, for whoever ran the plan to run then; null when nothing is left. */
    val later: LaterSteps? = null,
) {
    val undoable: Boolean get() = undo != null
}

/** What these steps say, one after the other. Several screens that wait for a tap are told of once. */
internal fun List<StepReport>.told(): String =
    filterIndexed { i, step -> !step.waiting || indexOfFirst { it.waiting } == i }
        .mapNotNull { it.say?.trim()?.takeIf { text -> text.isNotEmpty() } }
        .asSentences()

/** What a step says may have no full stop, and with another after it the two would be read as one sentence. */
internal fun List<String>.asSentences(): String =
    reduceOrNull { all, next -> if (all.last() in SENTENCE_ENDS) "$all $next" else "$all. $next" }.orEmpty()

/** Renders `say` texts. `he.variants` rotate per tool, so repeated requests do not sound the same. */
class SayRenderer(private val filters: TemplateFilters = TemplateFilters.STANDARD) {
    private companion object {
        /** More rows than this are a list to open in an app, not an answer. */
        const val MAX_ROWS = 20
    }

    private val turns = HashMap<String, Int>()
    private val cache = HashMap<String, Template?>()

    /** The success text of [tool], or null when it has none. */
    fun success(tool: Tool, scope: Scope): String? {
        val say = tool.say ?: return null
        val options = listOfNotNull(say.he) + say.heVariants
        if (options.isEmpty()) return null
        val turn = turns.merge(tool.id, 1, Int::plus)!! - 1
        return render(options[turn % options.size], scope)
    }

    /** The failure text (`he.fail`) of [tool], or null. */
    fun failure(tool: Tool, scope: Scope): String? = tool.say?.heFail?.let { render(it, scope) }

    /**
     * The `followups` of [tool] after a success (pack-format.md §5.9): those whose condition holds and whose label and
     * request have a value for every placeholder, rendered against [scope].
     */
    fun followUps(tool: Tool, scope: Scope): List<FollowUp> = tool.followups.mapNotNull { spec ->
        val condition = spec.condition
        val shown = condition == null ||
            try {
                Expression.parse(condition).test(scope)
            } catch (_: ExpressionException) {
                false
            }
        if (!shown) return@mapNotNull null
        val label = complete(spec.label.text, scope) ?: return@mapNotNull null
        val request = spec.request?.let { complete(it.text, scope) ?: return@mapNotNull null }
        FollowUp(label, request ?: label, spec.prefill)
    }

    /** The `ask` of [tool] after a success (pack-format.md §5.11), or null when a placeholder in it has no value. */
    fun ask(tool: Tool, scope: Scope): String? = tool.ask?.he?.let { complete(it, scope) }

    /**
     * The `rows` of [tool] after a success (pack-format.md §5.10): one for each item of its list, up to [MAX_ROWS],
     * with the item as `item`. An item whose title has a placeholder without a value gives no row.
     */
    fun rows(tool: Tool, scope: Scope): List<ResultRow> {
        val spec = tool.rows ?: return emptyList()
        val items = scope.lookup(spec.each.split('.')) as? List<*> ?: return emptyList()
        return items.asSequence().mapNotNull { item ->
            val at = scope.with("item", item)
            val title = spec.title.he?.let { complete(it, at) } ?: return@mapNotNull null
            ResultRow(
                title = title,
                detail = spec.detail?.he?.let { complete(it, at) },
                value = spec.value?.he?.let { complete(it, at) },
                badge = spec.badge?.let { complete(it, at) },
                icon = spec.icon?.let { complete(it, at) },
                request = spec.request?.he?.let { complete(it, at) },
                call = (item as? Map<*, *>)?.get("call")?.toString()?.ifBlank { null },
            )
        }.take(MAX_ROWS).toList()
    }

    /** Renders [text] as a template; text that does not parse is returned as it is. */
    fun render(text: String, scope: Scope): String {
        val template = cache.getOrPut(text) { runCatching { Template.parse(text) }.getOrNull() } ?: return text
        return template.render(scope, filters, prose = true).trim()
    }

    /** Like [render], or null when a placeholder has no value or [text] does not parse. */
    private fun complete(text: String, scope: Scope): String? {
        val template = cache.getOrPut(text) { runCatching { Template.parse(text) }.getOrNull() } ?: return null
        return template.renderComplete(scope, filters, prose = true)?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * Calls tools by id: a builtin from the [builtins] map, an intent through the [launcher], or `steps` with nested
 * calls. Params get their defaults, entity params become [EntityValue]s (resolved by [entities] when given),
 * `requires` is checked, and `fallback` tools are tried in order when an intent has no handler or a requirement is not
 * met.
 */
class ToolInvoker(
    private val registry: SkillRegistry,
    private val builtins: Map<String, Builtin>,
    private val launcher: IntentLauncher,
    private val capabilities: CapabilityChecker = AllCapabilities,
    private val filters: TemplateFilters = TemplateFilters.STANDARD,
    private val fields: ValueFields = ValueFields(),
    private val say: SayRenderer = SayRenderer(filters),
    private val listener: InvocationListener? = null,
    private val entities: EntityResolver? = null,
    /** When the zmanim are, for a time that a saved plan keeps in the words of one ([EngineOptions.zmanim]). */
    private val zmanim: suspend () -> Zmanim? = { null },
) {
    /**
     * Whether what [toolId] changes can be put back after the process is gone ([BuiltinResult.restore]): it runs a
     * builtin whose spec says so (`restorable`). A tool of `steps` or an intent is not.
     */
    fun restorable(toolId: String): Boolean {
        val builtin = registry.tool(toolId)?.tool?.run?.builtin ?: toolId
        return registry.builtins[builtin]?.restorable == true
    }

    /** Whether [toolId] is asked about each time it is requested (`confirm: always`): it sends, deletes or pays. */
    fun confirmsAlways(toolId: String): Boolean = registry.tool(toolId)?.tool?.confirm == ConfirmPolicy.ALWAYS

    /** Calls [toolId] with [args] (plain values or [EntityValue]s). Never throws, except for cancellation. */
    suspend fun invoke(toolId: String, args: Map<String, Any?>, context: BuiltinContext): ToolOutcome =
        invoke(toolId, args, context, depth = 0, visited = emptySet())

    /**
     * Runs [steps] in order against [scope]: `if` is checked first, `args` are rendered, and each result is added to
     * the scope under the step's id and `as` name, with `ok` and `error` fields.
     */
    suspend fun runSteps(steps: List<PlanStep>, scope: Scope, context: BuiltinContext): StepsResult =
        runSteps(steps, scope, context, depth = 0, visited = emptySet(), requireFinal = false)

    /** Whether [pause] is waited for in place: a short one, and any in a dry run, which does not wait at all. */
    private fun inPlace(pause: Duration, context: BuiltinContext) = context.dryRun || pause <= WAIT_IN_PLACE

    /**
     * Renders a JSON argument against [scope]: whole-value templates keep their type, other strings become text. A
     * whole-value placeholder without a value (an optional param that was not said) is null, as it is empty inside
     * text; a string that does not parse as a template stays as it is.
     */
    fun renderArg(value: JsonElement, scope: Scope): Any? = when (value) {
        is JsonPrimitive ->
            if (value.isString) {
                val template = runCatching { Template.parse(value.content) }.getOrNull()
                if (template == null) value.content else template.evaluate(scope, filters)
            } else {
                Values.fromJson(value)
            }

        is JsonArray -> value.map { renderArg(it, scope) }

        is JsonObject -> value.mapValues { (_, v) -> renderArg(v, scope) }
    }

    /** Renders an intent template into the intent to launch. Throws [IllegalArgumentException] for a bad extra. */
    fun renderIntent(intent: IntentTemplate, scope: Scope): ResolvedIntent {
        fun text(template: String): String = renderText(template, scope)
        return ResolvedIntent(
            action = text(intent.action),
            data = intent.data?.let { text(it) }?.takeIf { it.isNotBlank() },
            packageName = intent.packageName?.let { text(it) }?.takeIf { it.isNotBlank() },
            component = intent.component,
            type = intent.type?.let { text(it) }?.takeIf { it.isNotBlank() },
            categories = intent.categories.map { text(it) },
            extras = intent.extras.mapValues { (key, spec) -> extra(key, spec, scope) },
            flags = intent.flags,
            target =
            when (intent.target) {
                IntentTargetKind.ACTIVITY -> IntentTarget.ACTIVITY
                IntentTargetKind.BROADCAST -> IntentTarget.BROADCAST
                IntentTargetKind.SERVICE -> IntentTarget.SERVICE
            },
        )
    }

    /** The scope a tool's templates see: its bound (and resolved) params and `now`. */
    suspend fun scopeFor(tool: Tool, args: Map<String, Any?>, context: BuiltinContext): Scope =
        Scope.of(bind(tool, args, context), context.now, fields)

    private fun renderText(text: String, scope: Scope): String =
        runCatching { Template.parse(text) }.getOrNull()?.render(scope, filters) ?: text

    private suspend fun invoke(
        toolId: String,
        args: Map<String, Any?>,
        context: BuiltinContext,
        depth: Int,
        visited: Set<String>,
    ): ToolOutcome {
        if (depth > MAX_DEPTH) return ToolOutcome(toolId, ok = false, error = "calls are nested too deeply")
        val registered = registry.tool(toolId)
        if (registered == null) {
            val builtin = builtins[toolId] ?: return ToolOutcome(toolId, ok = false, error = "unknown tool '$toolId'")
            return callBuiltin(toolId, builtin, args.mapValues { (_, v) -> Values.plain(v) }, context)
        }
        val tool = registered.tool
        val values = bind(tool, args, context)
        val scope = Scope.of(values, context.now, fields)
        val absent = tool.params.filter { (name, spec) -> spec.required && values[name] == null }.keys
        if (absent.isNotEmpty()) {
            return failed(tool, scope, "missing required params: ${absent.joinToString(", ")}")
        }
        val missing = capabilities.missing(tool.requires, builtins.keys)
        val outcome =
            if (missing != null) {
                ToolOutcome(toolId, ok = false, error = missing.toString(), missing = missing)
            } else {
                run(tool, values, scope, context, depth, visited + toolId)
            }
        val sayScope = scope.with(outcome.stepValues).with("result", outcome.data)
        if (outcome.waiting) return outcome.copy(say = WAITS)
        if (outcome.ok) {
            return outcome.copy(
                say = say.success(tool, sayScope),
                followUps = say.followUps(tool, sayScope),
                rows = say.rows(tool, sayScope),
                ask = say.ask(tool, sayScope),
            )
        }
        val retry = outcome.missing != null || outcome.error == NO_HANDLER
        if (retry) {
            // Each tool of the chain is tried once, in this tool's order: a fallback's own fallbacks skip the ones
            // that this tool tries itself.
            val chain = tool.fallback.filterNot { it in visited || it == toolId }
            val skip = visited + toolId + chain
            for (fallback in chain) {
                val other = invoke(fallback, args, context, depth + 1, skip)
                if (other.ok) return other.copy(toolId = toolId)
            }
        }
        return outcome.copy(say = outcome.say ?: say.failure(tool, sayScope))
    }

    private suspend fun run(
        tool: Tool,
        values: Map<String, Any?>,
        scope: Scope,
        context: BuiltinContext,
        depth: Int,
        visited: Set<String>,
    ): ToolOutcome {
        val run = tool.run
        val builtinId = run.builtin
        val intent = run.intent
        return when {
            builtinId != null -> {
                val builtin = builtins[builtinId]
                    ?: return ToolOutcome(tool.id, ok = false, error = "builtin '$builtinId' is not available")
                val args = run.args?.mapValues { (_, v) -> Values.plain(renderArg(v, scope)) }
                    ?: values.mapValues { (_, v) -> Values.plain(v) }
                callBuiltin(tool.id, builtin, args, context)
            }

            intent != null -> launch(tool, intent, scope)

            else -> {
                val steps = run.steps.orEmpty().mapIndexed { i, step -> step.toPlanStep(i) }
                val result = runSteps(steps, scope, context, depth, visited, requireFinal = true)
                ToolOutcome(
                    tool.id,
                    ok = result.ok,
                    data = result.data,
                    error = result.error,
                    undo = result.undo,
                    restore = result.steps.flatMap { it.restore },
                    intents = result.steps.flatMap { it.intents },
                    steps = result.steps,
                    stepValues = result.values,
                    waiting = result.ok && result.steps.any { it.waiting },
                    asks = result.steps.firstNotNullOfOrNull { it.asks },
                )
            }
        }
    }

    private suspend fun callBuiltin(
        toolId: String,
        builtin: Builtin,
        args: Map<String, Any?>,
        context: BuiltinContext,
    ): ToolOutcome {
        listener?.onBuiltin(builtin.id, args)
        val result =
            try {
                builtin.invoke(args, context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BuiltinResult.fail("${builtin.id}: ${e.message ?: e::class.simpleName}")
            }
        val data = result.data.mapValues { (_, v) -> Values.plain(v) }
        val restore = listOfNotNull(result.restore.takeIf { result.ok && !context.dryRun })
        return ToolOutcome(
            toolId,
            ok = result.ok,
            data = data,
            error = result.error,
            undo = result.undo,
            restore = restore,
            say = result.say.takeIf { !result.ok },
            waiting = result.ok && result.waiting,
            asks = result.asks.takeIf { !result.ok && context.mayAsk },
            pause = result.pause.takeIf { result.ok },
            putsBack = result.ok && result.putsBack,
        )
    }

    /**
     * Puts back one state ([Restore]). It calls the builtin itself and not a tool of the same id, whose `args` would
     * leave out what the state was changed to ([Restore.args]): one that was changed by hand since stays as it is.
     */
    suspend fun putBack(restore: Restore, context: BuiltinContext): ToolOutcome {
        val builtin = builtins[restore.builtin]
            ?: return ToolOutcome(restore.builtin, ok = false, error = "builtin '${restore.builtin}' is not available")
        return callBuiltin(restore.builtin, builtin, restore.args, context)
    }

    /** `steps.restore`: puts back [changed], last one first. Nothing to put back is a failure, but in a dry run. */
    private suspend fun ToolOutcome.putBack(changed: List<Restore>, context: BuiltinContext): ToolOutcome {
        if (context.dryRun) return this
        if (changed.isEmpty()) return failedStep("nothing to put back", context)
        val failed = changed.asReversed().map { putBack(it, context) }.firstOrNull { !it.ok } ?: return this
        return failedStep(failed.error ?: "it was not put back", context)
    }

    private suspend fun launch(tool: Tool, template: IntentTemplate, scope: Scope): ToolOutcome {
        val intent =
            try {
                renderIntent(template, scope)
            } catch (e: IllegalArgumentException) {
                return ToolOutcome(tool.id, ok = false, error = e.message)
            }
        listener?.onIntent(tool.id, intent)
        return when (val result = launcher.launch(intent)) {
            LaunchResult.Launched -> ToolOutcome(tool.id, ok = true, intents = listOf(intent))
            LaunchResult.Waiting -> ToolOutcome(tool.id, ok = true, intents = listOf(intent), waiting = true)
            LaunchResult.NoHandler -> ToolOutcome(tool.id, ok = false, error = NO_HANDLER, intents = listOf(intent))
            is LaunchResult.Failed -> ToolOutcome(tool.id, ok = false, error = result.reason, intents = listOf(intent))
        }
    }

    /**
     * With [requireFinal] (the steps of a tool), the run fails when every step after the last step without an `if`
     * was skipped: the tool did not do what it is for, so its `he.fail` is said ("לא מצאתי את … באנשי הקשר"). An
     * if/else, two steps with opposite conditions, runs one of them and succeeds.
     */
    private suspend fun runSteps(
        steps: List<PlanStep>,
        scope: Scope,
        context: BuiltinContext,
        depth: Int,
        visited: Set<String>,
        requireFinal: Boolean,
    ): StepsResult {
        var current = scope
        val values = LinkedHashMap<String, Any?>()
        val reports = mutableListOf<StepReport>()
        val undos = mutableListOf<suspend () -> Unit>()
        var data: Map<String, Any?> = emptyMap()
        var error: String? = null
        var later: Pair<Duration, List<PlanStep>>? = null
        // What the steps changed and none put back yet.
        val changed = context.changed.toMutableList()
        for ((index, step) in steps.withIndex()) {
            if (later != null) {
                reports += StepReport(step.id, step.call, StepStatus.LATER)
                continue
            }
            if (error != null) {
                reports += StepReport(step.id, step.call, StepStatus.NOT_RUN)
                continue
            }
            val condition = step.condition
            if (condition != null) {
                val passed =
                    try {
                        Expression.parse(condition).test(current)
                    } catch (e: ExpressionException) {
                        error = "step ${step.id}: bad condition: ${e.message}"
                        reports += StepReport(step.id, step.call, StepStatus.FAILED, error = error)
                        continue
                    }
                if (!passed) {
                    reports += StepReport(step.id, step.call, StepStatus.SKIPPED)
                    continue
                }
            }
            val args = step.args.mapValues { (_, v) -> renderArg(v, current) }
            val started = System.nanoTime()
            val left = steps.drop(index + 1)
            // What the plan said until now; a step of a tool says nothing by itself.
            val said = if (depth == 0) reports.lastOrNull { !it.say.isNullOrBlank() }?.say else null
            val here = context.copy(said = said ?: context.said, changed = emptyList(), next = left.firstOrNull()?.call)
            val called = invoke(step.call, args, here, depth + 1, visited)
            val outcome = when {
                called.putsBack -> called.putBack(changed.toList(), context).also { changed.clear() }

                called.pause == null -> called

                left.isEmpty() -> called.failedStep("nothing comes after the wait", context)

                // The steps of a tool are one action, which cannot be left in the middle.
                depth > 0 && !inPlace(called.pause, context) -> called.failedStep("a long wait inside a tool", context)

                else -> called
            }
            outcome.pause?.let { pause ->
                if (!inPlace(pause, context)) {
                    later = pause to left
                } else if (!context.dryRun) {
                    delay(pause.toMillis())
                }
            }
            val millis = (System.nanoTime() - started) / 1_000_000
            reports +=
                StepReport(
                    id = step.id,
                    call = step.call,
                    status = if (outcome.ok) StepStatus.OK else StepStatus.FAILED,
                    ranToolId = outcome.ranToolId,
                    data = outcome.data,
                    error = outcome.error,
                    durationMillis = millis,
                    undoable = outcome.undo != null,
                    restore = if (outcome.ok) outcome.restore else emptyList(),
                    say = outcome.say,
                    followUps = outcome.followUps,
                    rows = outcome.rows,
                    ask = outcome.ask,
                    intents = outcome.intents,
                    missing = outcome.missing,
                    waiting = outcome.waiting,
                    asks = outcome.asks,
                )
            val value = outcome.data + mapOf("ok" to outcome.ok, "error" to outcome.error)
            val named = listOfNotNull(step.id, step.alias).associateWith { value }
            values += named
            current = current.with(named)
            if (outcome.ok) {
                changed += outcome.restore
                outcome.undo?.let { undos += it }
                data = outcome.data
            } else if (step.onError != OnError.CONTINUE) {
                error = outcome.error ?: "step ${step.id} failed"
            }
        }
        if (error == null && requireFinal) {
            val final = steps.indices.reversed().takeWhile { steps[it].condition != null }.reversed()
            if (final.isNotEmpty() && final.all { reports[it].status == StepStatus.SKIPPED }) {
                error = "no step ran: " + final.joinToString(" / ") { "${steps[it].condition}" }
            }
        }
        val undo: (suspend () -> Unit)? =
            if (undos.isEmpty()) null else suspend { undos.asReversed().forEach { it() } }
        return StepsResult(error == null, reports, data, error, undo, values, later, changed)
    }

    /** This step, which the steps around it leave with nothing to do: its tool's `he.fail` is said. */
    private fun ToolOutcome.failedStep(error: String, context: BuiltinContext): ToolOutcome {
        val tool = registry.tool(toolId)?.tool
        val why = tool?.let { this@ToolInvoker.say.failure(it, Scope.of(emptyMap(), context.now, fields)) }
        return copy(ok = false, error = error, say = why, pause = null)
    }

    /** Params with defaults applied; entity params as resolved [EntityValue]s, and times in words as they are now. */
    private suspend fun bind(tool: Tool, args: Map<String, Any?>, context: BuiltinContext): Map<String, Any?> {
        val values = LinkedHashMap<String, Any?>()
        for ((name, value) in args) values[name] = value
        for ((name, spec) in tool.params) {
            val given = values[name]
            val value = given ?: spec.default?.let { Values.fromJson(it) }
            val type = spec.type.slotType
            val said = SaidTimes.of(spec, value)
            values[name] = when {
                type.isEntity -> entity(value)?.let { resolve(type, it, context) }
                said != null -> SaidTimes.read(said, spec, context.now, if (ZmanTimes.areIn(said)) zmanim() else null)
                else -> value
            }
        }
        return values
    }

    private suspend fun resolve(type: SlotType, entity: EntityValue, context: BuiltinContext): EntityValue {
        val resolver = entities ?: return entity
        if (entity.query.isBlank()) return entity
        val resolved =
            try {
                resolver.resolve(type, entity.query, context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return entity
        return entity.copy(fields = resolved.filterKeys { it != "query" } + entity.fields)
    }

    private fun entity(value: Any?): EntityValue? = when (value) {
        null -> null

        is EntityValue -> value

        is Map<*, *> -> EntityValue(
            Values.text(value["query"] ?: value),
            value.entries.filter { it.key != "query" }.associate { (k, v) -> k.toString() to v },
        )

        else -> EntityValue(Values.text(value))
    }

    private fun extra(key: String, spec: ExtraSpec, scope: Scope): ExtraValue {
        val value = renderArg(spec.value, scope)
        fun number(): Double = Values.toNumber(value)
            ?: throw IllegalArgumentException("extra '$key': '${Values.text(value)}' is not a number")
        fun list(): List<Any?> = when (value) {
            is List<*> -> value
            null -> emptyList()
            else -> Values.text(value).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }
        return when (spec.type) {
            ExtraType.STRING -> ExtraValue.Str(Values.text(value))

            ExtraType.INT -> ExtraValue.IntV(number().toInt())

            ExtraType.LONG -> ExtraValue.LongV(number().toLong())

            ExtraType.DOUBLE -> ExtraValue.DoubleV(number())

            ExtraType.BOOL -> ExtraValue.Bool(Values.truthy(value))

            ExtraType.STRING_LIST -> ExtraValue.StrList(list().map { Values.text(it) })

            ExtraType.INT_LIST -> ExtraValue.IntList(
                list().map {
                    Values.toNumber(it)?.toInt() ?: throw IllegalArgumentException("extra '$key': not a number list")
                },
            )
        }
    }

    private fun failed(tool: Tool, scope: Scope, error: String): ToolOutcome =
        ToolOutcome(tool.id, ok = false, error = error, say = say.failure(tool, scope))

    companion object {
        /** The error of an intent that no installed app handles; `fallback` tools are tried after it. */
        const val NO_HANDLER = "no app handles the intent"

        /** What is said of a screen that could not come up by itself ([LaunchResult.Waiting]). */
        const val WAITS = "הכנתי התראה: נגיעה בה פותחת את המסך."
        private const val MAX_DEPTH = 8

        /** The longest wait that the run itself waits for; after a longer one the rest is a run of its own (ADR-0027). */
        val WAIT_IN_PLACE: Duration = Duration.ofSeconds(10)
    }
}

/** The result of [ToolInvoker.runSteps]. */
data class StepsResult(
    val ok: Boolean,
    val steps: List<StepReport>,
    /** The result of the last step that ran. */
    val data: Map<String, Any?>,
    val error: String?,
    val undo: (suspend () -> Unit)?,
    /** Every step's result (with `ok` and `error`) by id and `as` name. */
    val values: Map<String, Any?>,
    /** How long the steps that are left wait, and these steps, when a wait was too long to wait for in place. */
    val later: Pair<Duration, List<PlanStep>>? = null,
    /** What puts back what the steps changed and did not put back themselves. */
    val changed: List<Restore> = emptyList(),
)

/** A `run.steps` entry as a plan step; steps without an id are named `step1`, `step2`… */
fun StepSpec.toPlanStep(index: Int): PlanStep =
    PlanStep(id ?: "step${index + 1}", call, args, condition, alias, onError ?: OnError.STOP)

/** The value a param gets when it is missing: its `default`, as a plain value. */
fun ParamSpec.defaultValue(): Any? = default?.let { Values.fromJson(it) }

/**
 * Runs plans (plan-ir.md §6): checks `conditions`, then runs the steps in order through the [invoker], and collects
 * a [RunReport] with every step's status, result, time and undo.
 */
class PlanRunner(private val invoker: ToolInvoker, private val fields: ValueFields = ValueFields()) {
    /**
     * Runs [plan]. [trigger] is the data of the trigger that fired an automation (`{trigger.x}`). Validate plans
     * first ([PlanValidator]); the runner reports problems as failed steps instead of throwing.
     *
     * With [ask] no step runs: when the conditions hold all of them are left in [RunReport.later], for whoever asks the
     * user to [resume] once they approve.
     */
    suspend fun run(
        plan: Plan,
        context: BuiltinContext,
        trigger: Map<String, Any?>? = null,
        ask: Boolean = false,
    ): RunReport {
        val base = trigger?.let { mapOf("trigger" to it) }.orEmpty()
        val scope = Scope.of(base, context.now, fields)
        val conditions = plan.conditions?.let { test(it, scope, context) }
        if (conditions != null && !conditions.holds) {
            val steps = plan.steps.map { StepReport(it.id, it.call, StepStatus.NOT_RUN) }
            val failed = conditions.error != null
            return RunReport(
                plan,
                ok = !failed,
                steps = steps,
                conditionsMet = false,
                // Which condition stopped it, for the run log (U43): "לא התקיים: בזמן טעינה".
                say = conditions.say ?: conditions.text?.let { NOT_MET + it }.orEmpty(),
                error = conditions.error,
            )
        }
        if (ask) {
            return RunReport(
                plan,
                ok = true,
                steps = plan.steps.map { StepReport(it.id, it.call, StepStatus.LATER) },
                later = LaterSteps(Duration.ZERO, plan.left(plan.steps), trigger = trigger),
            )
        }
        return steps(plan, scope, context, trigger, emptyMap())
    }

    /** What is left of this plan when only [steps] are: its trigger came and its conditions were checked. */
    private fun Plan.left(steps: List<PlanStep>) =
        copy(kind = PlanKind.IMMEDIATE, trigger = null, conditions = null, steps = steps)

    /**
     * Runs the steps that waited ([later]) when their time has come, with [context] of that moment: they read the
     * results of the steps before the wait and the trigger as they were. The conditions were checked before the first
     * step, and are not checked again. Another long wait among them leaves [RunReport.later] again.
     */
    suspend fun resume(later: LaterSteps, context: BuiltinContext): RunReport {
        val base = later.values + later.trigger?.let { mapOf("trigger" to it) }.orEmpty()
        val scope = Scope.of(base, context.now, fields)
        return steps(later.plan, scope, context.copy(changed = later.changed), later.trigger, later.values)
    }

    private suspend fun steps(
        plan: Plan,
        scope: Scope,
        context: BuiltinContext,
        trigger: Map<String, Any?>?,
        before: Map<String, Any?>,
    ): RunReport {
        val result = invoker.runSteps(plan.steps, scope, context.copy(trigger = trigger.orEmpty()))
        val say = result.steps.filter { it.status == StepStatus.OK || it.status == StepStatus.FAILED }.told()
        val later = result.later?.let { (after, left) ->
            LaterSteps(after, plan.left(left), before + result.values, trigger, result.changed)
        }
        return RunReport(
            plan,
            result.ok,
            result.steps,
            say = say,
            error = result.error,
            undo = result.undo,
            later = later,
        )
    }

    /**
     * Whether a condition holds. One that cannot be checked (its tool failed: a permission was taken away, the device
     * did not say) is neither true nor false, and neither is its negation: "אם לא מחובר לוויפי" must not hold because
     * the network could not be read. `all` is false when any item is false, `any` is true when any item is true, and
     * otherwise an item that could not be checked makes the whole condition unchecked (plan-ir.md §4).
     */
    private suspend fun test(node: ConditionNode, scope: Scope, context: BuiltinContext): Check = when (node) {
        is ConditionNode.All -> combine(node.items, scope, context, decisive = false)

        is ConditionNode.AnyOf -> combine(node.items, scope, context, decisive = true)

        is ConditionNode.Not -> test(node.item, scope, context).let {
            if (it.error != null) it else Check(!it.holds, text = it.text?.let { text -> NOT + text })
        }

        is ConditionNode.Call -> {
            val args = node.call.args.mapValues { (_, v) -> invoker.renderArg(v, scope) }
            val outcome = invoker.invoke(node.call.call, args, context)
            if (outcome.ok) {
                val text = outcome.data["text"]?.let { Values.text(it) }?.ifBlank { null }
                Check(Values.truthy(outcome.data["value"] ?: true), text = text)
            } else {
                val why = outcome.error ?: outcome.missing?.toString() ?: "failed"
                Check(false, "condition ${node.call.call}: $why", outcome.say?.ifBlank { null })
            }
        }
    }

    /** [items] in order until one is [decisive] (true for `any`, false for `all`); an unchecked one waits for that. */
    private suspend fun combine(
        items: List<ConditionNode>,
        scope: Scope,
        context: BuiltinContext,
        decisive: Boolean,
    ): Check {
        var unchecked: Check? = null
        for (item in items) {
            val check = test(item, scope, context)
            when {
                check.error != null -> if (unchecked == null) unchecked = check
                check.holds == decisive -> return check
            }
        }
        return unchecked ?: Check(!decisive)
    }

    /**
     * A condition's answer: [holds], or, with [error], that it could not be checked; [say] is its tool's `he.fail`.
     * [text] is how the condition says itself ("בזמן טעינה"), when its tool says.
     */
    private class Check(
        val holds: Boolean,
        val error: String? = null,
        val say: String? = null,
        val text: String? = null,
    )

    private companion object {
        const val NOT_MET = "לא התקיים: "
        const val NOT = "לא "
    }
}

private val SENTENCE_ENDS = setOf('.', '!', '?', ':', '…')
