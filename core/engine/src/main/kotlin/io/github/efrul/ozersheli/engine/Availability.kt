package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.skills.IntentTargetKind
import io.github.efrul.ozersheli.skills.IntentTemplate
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.StepSpec
import io.github.efrul.ozersheli.skills.Tool
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** A builtin that a tool calls, and its arguments as the pack writes them: values, or templates over the params. */
data class BuiltinCall(val builtin: String, val args: Map<String, JsonElement>)

/**
 * What the tools of [registry] can do on this phone, asked without doing it, so that nothing is offered that cannot be
 * done here (docs/skills-system/pack-format.md §5.6): an app that is not installed, an intent that no app takes, an
 * Android that is too old. A permission that was not given is no reason: the assistant asks for it when the tool runs.
 */
class Availability(
    private val registry: SkillRegistry,
    /** The ids of the builtins this app has. */
    private val builtins: Set<String>,
    private val capabilities: CapabilityChecker,
    private val launcher: IntentLauncher,
    private val filters: TemplateFilters = TemplateFilters.STANDARD,
) {
    /** Whether [toolId] can do something here, by itself or through one of its `fallback` tools. */
    fun runs(toolId: String): Boolean = runs(toolId, emptyMap(), emptySet())

    /**
     * The entries of the list that [param] of [toolId] is chosen from, without those that cannot be done here: "בוויז"
     * where Waze is not installed. An entry whose id is a package is the app of that package; for any other, the steps
     * that it chooses (`if: "app == 'waze'"`) are asked. Empty for a param without a list.
     */
    fun choices(toolId: String, param: String): List<ListEntry> =
        registry.listEntries(toolId, param).orEmpty().filter { takes(toolId, param, it.id) }

    /**
     * Whether [id] can be chosen for [param] of [toolId] here: an entry of its list, or the package of an app outside
     * the list where the pack takes any (`package: "{player}"`).
     */
    fun takes(toolId: String, param: String, id: String): Boolean {
        val tool = registry.tool(toolId)?.tool ?: return false
        val listed = registry.listEntries(toolId, param).orEmpty().any { it.id == id }
        val app = PACKAGE.matches(id)
        if ((!listed && !app) || (app && !capabilities.isInstalled(id))) return false
        val scope = scopeOf(tool, mapOf(param to id))
        // Without steps, only a param that names the app of the intent says more.
        val steps = tool.run.steps
            ?: return tool.run.intent?.takeIf { it.packageName.names(param) }?.let { handled(it, scope) } ?: listed
        val choosing = steps.filter { step -> param in step.conditionReferences() }
        if (choosing.isEmpty()) return steps.firstNotNullOfOrNull { opens(it, param, id) } ?: listed
        // What the choice surely runs has to run here; of what depends on the steps before it too, one is enough.
        val sure = choosing.filter { it.runsIf(scope, steps) == true }
        val open = choosing.filter { it.runsIf(scope, steps) == null }
        return sure.all { chosen(it, scope, param, id) } &&
            (sure.isNotEmpty() || open.any { chosen(it, scope, param, id) })
    }

    /**
     * Whether the app [id] can be opened by the tool that [step] passes [param] on to, one with an intent for the app it
     * is given; null when the step passes it on to none.
     */
    private fun opens(step: StepSpec, param: String, id: String): Boolean? {
        val tool = registry.tool(step.call)?.tool ?: return null
        val name = step.args.entries.firstOrNull { (_, value) -> (value as? JsonPrimitive)?.content.names(param) }?.key
        return name?.takeIf { tool.run.intent?.packageName.names(it) }?.let { takes(tool.id, it, id) }
    }

    /**
     * What [param] of [toolId] is when nothing was chosen: the pack's default, or the first that can be done here when
     * the default cannot. Null for a param without a default, which leaves the choice to Android.
     */
    fun default(toolId: String, param: String): String? {
        val spec = registry.tool(toolId)?.tool?.params?.get(param)
        val default = (spec?.default as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (spec.list == null || takes(toolId, param, default)) return default
        return choices(toolId, param).firstOrNull()?.id ?: default
    }

    /**
     * The builtins that [toolId] surely calls here by itself, with their arguments as the pack writes them
     * (`{contact.query}`): what the request gives to the phone's own things, a contact, a list, a note. [chosen] are the
     * answers that were kept ([ChoiceStore]), by their key, and [params] what the request says: with Waze chosen, "הביתה"
     * asks nobody where home is, and "לסבתא" asks where she lives.
     */
    fun calls(
        toolId: String,
        chosen: Map<String, String> = emptyMap(),
        params: Map<String, JsonElement> = emptyMap(),
    ): List<BuiltinCall> {
        val tool = registry.tool(toolId)?.tool ?: return emptyList()
        val run = tool.run
        run.builtin?.let { id ->
            return listOf(BuiltinCall(id, run.args ?: tool.params.mapValues { (name, _) -> JsonPrimitive("{$name}") }))
        }
        val steps = run.steps ?: return emptyList()
        val choices = tool.params.filterValues { it.list != null }.keys
            .mapNotNull { param -> choice(toolId, param, chosen)?.let { param to it } }.toMap()
        val scope = scopeOf(tool, choices + params.mapValues { (_, value) -> Values.fromJson(value) })
        return steps.filter { it.call in builtins && it.runsIf(scope, steps) == true }
            .map { BuiltinCall(it.call, it.args) }
    }

    /**
     * Whether [toolId] surely opens a screen of another app or of the phone here, asked as [calls] is: while nobody
     * looks at the assistant, Android does not let it (docs/platform/automation.md §9).
     */
    fun opensScreen(
        toolId: String,
        chosen: Map<String, String> = emptyMap(),
        params: Map<String, JsonElement> = emptyMap(),
    ): Boolean = opensScreen(toolId, chosen, params.mapValues { (_, value) -> Values.fromJson(value) }, emptySet())

    private fun opensScreen(
        toolId: String,
        chosen: Map<String, String>,
        args: Map<String, Any?>,
        visited: Set<String>,
    ): Boolean {
        val tool = registry.tool(toolId)?.tool
        if (tool == null || toolId in visited) return false
        val run = tool.run
        run.intent?.let { return it.target == IntentTargetKind.ACTIVITY }
        run.builtin?.let { return registry.builtins[it]?.opensScreen == true }
        val steps = run.steps.orEmpty()
        val choices = tool.params.filterValues { it.list != null }.keys
            .mapNotNull { param -> choice(toolId, param, chosen)?.let { param to it } }.toMap()
        val scope = scopeOf(tool, choices + args)
        return steps.any { step ->
            step.runsIf(scope, steps) == true && opensScreen(step.call, chosen, args(step, scope), visited + toolId)
        }
    }

    /** What [param] of [toolId] is when the request does not say: what was kept, or the default. */
    private fun choice(toolId: String, param: String, chosen: Map<String, String>): String? {
        val found = registry.tool(toolId) ?: return null
        val kept = chosen["${found.pack?.id ?: toolId}/${found.tool.params[param]?.list}"]
        return kept?.takeIf { it != ChoiceStore.ASK && takes(toolId, param, it) } ?: default(toolId, param)
    }

    /** The packages that choosing [id] for [param] of [toolId] opens or needs; empty when it names none. */
    fun packages(toolId: String, param: String, id: String): Set<String> {
        val tool = registry.tool(toolId)?.tool ?: return emptySet()
        val scope = scopeOf(tool, mapOf(param to id))
        val called = tool.run.steps.orEmpty()
            .filter { param in it.conditionReferences() && it.mayRun(scope, tool.run.steps.orEmpty()) }
            .mapNotNull { step -> registry.tool(step.call)?.tool?.let { it to scopeOf(it, args(step, scope)) } }
        val found = (called + (tool to scope)).flatMap { (each, values) ->
            each.requires?.let { it.apps + it.anyApp }.orEmpty() +
                listOfNotNull(each.run.intent?.packageName?.let { text(it, values) }?.ifBlank { null })
        }
        return if (PACKAGE.matches(id)) found.toSet() + id else found.toSet()
    }

    /**
     * The step that choosing [id] for [param] leads to: the tool itself, and through its fallback only when the app it
     * needs is here. A tool that the choice is passed on to, to choose by it once more, answers for itself.
     */
    private fun chosen(step: StepSpec, scope: Scope, param: String, id: String): Boolean {
        val tool = registry.tool(step.call)?.tool ?: return step.call in builtins
        step.args.entries
            .firstOrNull { (name, value) ->
                (value as? JsonPrimitive)?.content.names(param) && registry.listEntries(tool.id, name) != null
            }
            ?.let { (name, _) -> return takes(tool.id, name, id) }
        val args = args(step, scope)
        val needsApp = tool.requires?.let { it.apps + it.anyApp }.orEmpty().isNotEmpty()
        return itself(tool, args) || (needsApp && meets(tool) && runs(tool.id, args, emptySet()))
    }

    private fun runs(toolId: String, args: Map<String, Any?>, visited: Set<String>): Boolean {
        val tool = registry.tool(toolId)?.tool ?: return toolId in builtins
        if (toolId in visited) return false
        val seen = visited + toolId
        return itself(tool, args, seen) || tool.fallback.any { runs(it, args, seen) }
    }

    /** Whether [tool] can run without its fallback. */
    private fun itself(tool: Tool, args: Map<String, Any?>, visited: Set<String> = setOf(tool.id)): Boolean {
        if (!meets(tool)) return false
        val scope = scopeOf(tool, args)
        val run = tool.run
        run.builtin?.let { return it in builtins }
        run.intent?.let { return handled(it, scope) }
        val steps = run.steps.orEmpty().filter { it.mayRun(scope, run.steps.orEmpty()) }
        val (sure, conditional) = steps.partition { it.condition == null }
        return sure.all { runs(it.call, args(it, scope), visited) } &&
            (conditional.isEmpty() || conditional.any { runs(it.call, args(it, scope), visited) })
    }

    /** `requires`, but for permissions. */
    private fun meets(tool: Tool): Boolean =
        capabilities.missing(tool.requires?.copy(permissions = emptyList()), builtins) == null

    private fun handled(intent: IntentTemplate, scope: Scope): Boolean = launcher.handles(
        ResolvedIntent(
            action = text(intent.action, scope),
            data = intent.data?.let { text(it, scope) }?.ifBlank { null },
            packageName = intent.packageName?.let { text(it, scope) }?.ifBlank { null },
            component = intent.component,
            type = intent.type?.let { text(it, scope) }?.ifBlank { null },
            categories = intent.categories.map { text(it, scope) },
            target = when (intent.target) {
                IntentTargetKind.ACTIVITY -> IntentTarget.ACTIVITY
                IntentTargetKind.BROADCAST -> IntentTarget.BROADCAST
                IntentTargetKind.SERVICE -> IntentTarget.SERVICE
            },
        ),
    )

    /** What the tool's templates see: [args], and the defaults of the params that have none. */
    private fun scopeOf(tool: Tool, args: Map<String, Any?>): Scope =
        Scope(tool.params.mapValues { (name, spec) -> args[name] ?: spec.default?.let(Values::fromJson) })

    private fun args(step: StepSpec, scope: Scope): Map<String, Any?> =
        step.args.mapValues { (_, value) -> argument(value, scope) }

    private fun argument(value: JsonElement, scope: Scope): Any? = when {
        value is JsonPrimitive && value.isString ->
            runCatching { Template.parse(value.content).evaluate(scope, filters) }.getOrNull()

        else -> Values.fromJson(value)
    }

    private fun text(template: String, scope: Scope): String =
        runCatching { Template.parse(template).render(scope, filters) }.getOrDefault(template)

    private fun String?.names(param: String): Boolean =
        this != null && runCatching { Template.parse(this).placeholders.any { it.root == param } }.getOrDefault(false)

    private fun StepSpec.conditionReferences(): Set<String> =
        condition?.let { runCatching { Expression.parse(it).references }.getOrNull() }.orEmpty()

    /** Whether its condition holds; null when that depends on what the steps before it answer. */
    private fun StepSpec.runsIf(scope: Scope, steps: List<StepSpec>): Boolean? {
        val condition = condition ?: return true
        val unknown = steps.flatMap { listOfNotNull(it.id, it.alias) }.toSet() + "result"
        return runCatching { Expression.parse(condition).test(scope, unknown) }.getOrNull()
    }

    private fun StepSpec.mayRun(scope: Scope, steps: List<StepSpec>): Boolean = runsIf(scope, steps) != false

    private companion object {
        /** An id that names an app: `com.spotify.music`. */
        val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    }
}
