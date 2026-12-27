package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.JsonPath
import io.github.efrul.ozersheli.skills.LoadedPack
import io.github.efrul.ozersheli.skills.PackCheck
import io.github.efrul.ozersheli.skills.PackCheckContext
import io.github.efrul.ozersheli.skills.PackPatterns
import io.github.efrul.ozersheli.skills.Severity
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.Tool
import io.github.efrul.ozersheli.skills.ToolKind
import io.github.efrul.ozersheli.skills.ValidationIssue
import io.github.efrul.ozersheli.skills.ValueChecks
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

/** Checks of `{templates}` and `if` expressions, shared by [PlanValidator] and [EngineChecks]. */
internal class TemplateChecks(private val filters: TemplateFilters, private val out: MutableList<ValidationIssue>) {
    /** Checks [text] at [path]: syntax, known filters and placeholder roots in [names]. */
    fun template(text: String, names: Set<String>, path: JsonPath, rule: String, toolId: String? = null) {
        val template =
            try {
                Template.parse(text)
            } catch (e: TemplateException) {
                out += issue(rule, "bad template \"$text\": ${e.message}", path, toolId)
                return
            }
        for (placeholder in template.placeholders) {
            if (placeholder.root !in names) {
                val known = names.sorted().joinToString(", ")
                out += issue(rule, "{${placeholder.path.joinToString(".")}} is not defined here ($known)", path, toolId)
            }
            for (filter in placeholder.filters.filterNot { it.name in filters }) {
                val known = filters.names.sorted().joinToString(", ")
                out += issue(rule, "unknown filter '${filter.name}' (known: $known)", path, toolId)
            }
        }
    }

    /** Checks every string inside a JSON value (args may nest lists and objects). */
    fun json(value: JsonElement, names: Set<String>, path: JsonPath, rule: String, toolId: String? = null) {
        when (value) {
            is JsonPrimitive -> if (value.isString) template(value.content, names, path, rule, toolId)
            is JsonArray -> value.forEachIndexed { i, item -> json(item, names, path.index(i), rule, toolId) }
            is JsonObject -> value.forEach { (key, item) -> json(item, names, path.key(key), rule, toolId) }
        }
    }

    /** Checks an `if` expression: syntax and the names it reads. */
    fun expression(text: String, names: Set<String>, path: JsonPath, rule: String, toolId: String? = null) {
        val expression =
            try {
                Expression.parse(text)
            } catch (e: ExpressionException) {
                out += issue(rule, "bad condition \"$text\" at ${e.position}: ${e.message}", path, toolId)
                return
            }
        for (name in expression.references.filterNot { it in names }) {
            val known = names.sorted().joinToString(", ")
            out += issue(rule, "the condition reads '$name', which is not defined here ($known)", path, toolId)
        }
    }

    /** Adds an error of [rule] at [path]. */
    fun error(rule: String, path: JsonPath, message: String, toolId: String? = null) {
        out += issue(rule, message, path, toolId)
    }

    private fun issue(rule: String, message: String, path: JsonPath, toolId: String?) =
        ValidationIssue(Severity.ERROR, rule, message, path.value, toolId = toolId)
}

/**
 * Template and expression checks of packs, plugged into `PackValidator` (rules `template` and `expression`):
 * placeholders must name a param, `now`, `result` (in `say` and `followups`) or an earlier step; filters must exist;
 * conditions must parse.
 */
class EngineChecks(private val filters: TemplateFilters = TemplateFilters.STANDARD) : PackCheck {
    override fun check(pack: LoadedPack, context: PackCheckContext): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val checks = TemplateChecks(filters, issues)
        pack.pack?.tools?.forEachIndexed { i, tool -> checkTool(tool, JsonPath.ROOT.key("tools").index(i), checks) }
        return issues
    }

    private fun checkTool(tool: Tool, path: JsonPath, checks: TemplateChecks) {
        val params = tool.params.keys + NOW
        val runPath = path.key("run")
        tool.run.args?.forEach { (key, value) ->
            checks.json(value, params, runPath.key("args").key(key), TEMPLATE, tool.id)
        }
        tool.run.intent?.let { intent ->
            val at = runPath.key("intent")
            checks.template(intent.action, params, at.key("action"), TEMPLATE, tool.id)
            intent.data?.let { checks.template(it, params, at.key("data"), TEMPLATE, tool.id) }
            intent.packageName?.let { checks.template(it, params, at.key("package"), TEMPLATE, tool.id) }
            intent.type?.let { checks.template(it, params, at.key("type"), TEMPLATE, tool.id) }
            intent.extras.forEach { (key, extra) ->
                checks.json(extra.value, params, at.key("extras").key(key), TEMPLATE, tool.id)
            }
        }
        val stepNames = LinkedHashSet<String>()
        tool.run.steps?.forEachIndexed { i, step ->
            val at = runPath.key("steps").index(i)
            val visible = params + stepNames
            step.condition?.let { checks.expression(it, visible, at.key("if"), EXPRESSION, tool.id) }
            step.args.forEach { (key, value) ->
                checks.json(value, visible, at.key("args").key(key), TEMPLATE, tool.id)
            }
            stepNames += listOfNotNull(step.id, step.alias)
        }
        val sayNames = params + stepNames + RESULT
        tool.say?.let { say ->
            val sayPath = path.key("say")
            say.he?.let { checks.template(it, sayNames, sayPath.key("he"), TEMPLATE, tool.id) }
            say.heVariants.forEachIndexed { i, text ->
                checks.template(text, sayNames, sayPath.key("he.variants").index(i), TEMPLATE, tool.id)
            }
            say.heFail?.let { checks.template(it, sayNames, sayPath.key("he.fail"), TEMPLATE, tool.id) }
        }
        // Follow-ups are rendered after a success, like `say` (pack-format.md §5.9).
        tool.followups.forEachIndexed { i, followUp ->
            val at = path.key("followups").index(i)
            followUp.label.he?.let { checks.template(it, sayNames, at.key("label").key("he"), TEMPLATE, tool.id) }
            followUp.request?.he?.let {
                checks.template(it, sayNames, at.key("request").key("he"), TEMPLATE, tool.id)
            }
            followUp.condition?.let { checks.expression(it, sayNames, at.key("if"), EXPRESSION, tool.id) }
        }
        // The question at the end of the answer is about a row or a chip (pack-format.md §5.11).
        tool.ask?.he?.let { ask ->
            val at = path.key("ask")
            checks.template(ask, sayNames, at.key("he"), TEMPLATE, tool.id)
            if (tool.rows?.request == null && tool.followups.none { !it.prefill }) {
                checks.error(
                    TEMPLATE,
                    at,
                    "`ask` needs something to say yes to: rows with a `request`, or a follow-up",
                    tool.id,
                )
            }
        }
        // Rows too, with each item of their list as `item` (pack-format.md §5.10).
        tool.rows?.let { rows ->
            val at = path.key("rows")
            val list = rows.each.split('.')
            if (list.size < 2 || list.first() !in RESULT + stepNames || list.any { it.isEmpty() }) {
                val message = "`each` names a list of the result or of a step, such as result.items: '${rows.each}'"
                checks.error(TEMPLATE, at.key("each"), message, tool.id)
            }
            val rowNames = sayNames + ITEM
            val texts = listOf("title" to rows.title, "detail" to rows.detail, "value" to rows.value) +
                listOf("request" to rows.request)
            texts.forEach { (key, text) ->
                text?.he?.let { checks.template(it, rowNames, at.key(key).key("he"), TEMPLATE, tool.id) }
            }
            rows.badge?.let { checks.template(it, rowNames, at.key("badge"), TEMPLATE, tool.id) }
            rows.icon?.let { checks.template(it, rowNames, at.key("icon"), TEMPLATE, tool.id) }
        }
    }

    private companion object {
        const val TEMPLATE = "template"
        const val EXPRESSION = "expression"
        val NOW = setOf("now")
        val RESULT = setOf("result")
        val ITEM = setOf("item")
    }
}

/**
 * Checks a plan before it runs or is saved (plan-ir.md §6.1): every call exists and has the right kind, arguments
 * match the tool's params, templates and conditions are valid and read only `now`, `trigger` and earlier steps.
 * Every issue is an error; a plan is valid when the list is empty.
 */
class PlanValidator(
    private val registry: SkillRegistry,
    private val filters: TemplateFilters = TemplateFilters.STANDARD,
    /** A step may lack a value that its tool has a question for: whoever runs the plan is asked (plan-ir.md §6). */
    private val asks: Boolean = false,
) {
    fun validate(plan: Plan): List<ValidationIssue> {
        val out = mutableListOf<ValidationIssue>()
        val checks = TemplateChecks(filters, out)
        val root = JsonPath.ROOT
        fun error(rule: String, path: JsonPath, message: String) {
            out += ValidationIssue(Severity.ERROR, rule, message, path.value)
        }
        val base = setOf("now") + if (plan.trigger != null) setOf("trigger") else emptySet()
        when {
            plan.kind == PlanKind.AUTOMATION && plan.trigger == null ->
                error("plan-kind", root.key("trigger"), "an automation needs a trigger")

            plan.kind == PlanKind.IMMEDIATE && plan.trigger != null ->
                error("plan-kind", root.key("trigger"), "an immediate plan has no trigger")
        }
        plan.trigger?.let { checkCall(it, setOf(ToolKind.TRIGGER), setOf("now"), root.key("trigger"), checks, out) }
        plan.conditions?.let { checkCondition(it, base, root.key("conditions"), checks, out) }
        if (plan.steps.isEmpty()) error("plan-steps", root.key("steps"), "a plan needs at least one step")
        val names = LinkedHashSet(base)
        plan.steps.forEachIndexed { i, step ->
            val path = root.key("steps").index(i)
            step.condition?.let { checks.expression(it, names, path.key("if"), "plan-expression") }
            checkCall(PlanCall(step.call, step.args), ACTIONS, names, path, checks, out)
            for (name in listOfNotNull(step.id, step.alias)) {
                when {
                    !PackPatterns.NAME.matches(name) -> error("plan-id", path, "'$name' is not a valid name")
                    name in RESERVED -> error("plan-id", path, "'$name' is a reserved name")
                    !names.add(name) -> error("plan-id", path, "'$name' is used twice")
                }
            }
        }
        plan.options.cooldown?.let {
            try {
                Duration.parse(it)
            } catch (_: DateTimeParseException) {
                error("plan-options", root.key("options").key("cooldown"), "'$it' is not an ISO-8601 duration")
            }
        }
        return out
    }

    private fun checkCondition(
        node: ConditionNode,
        names: Set<String>,
        path: JsonPath,
        checks: TemplateChecks,
        out: MutableList<ValidationIssue>,
    ) {
        when (node) {
            is ConditionNode.All -> node.items.forEachIndexed { i, item ->
                checkCondition(item, names, path.key("all").index(i), checks, out)
            }

            is ConditionNode.AnyOf -> node.items.forEachIndexed { i, item ->
                checkCondition(item, names, path.key("any").index(i), checks, out)
            }

            is ConditionNode.Not -> checkCondition(node.item, names, path.key("not"), checks, out)

            is ConditionNode.Call -> checkCall(node.call, setOf(ToolKind.CONDITION), names, path, checks, out)
        }
    }

    private fun checkCall(
        call: PlanCall,
        kinds: Set<ToolKind>,
        names: Set<String>,
        path: JsonPath,
        checks: TemplateChecks,
        out: MutableList<ValidationIssue>,
    ) {
        val registered = registry.tool(call.call)
        if (registered == null) {
            out += ValidationIssue(Severity.ERROR, "plan-call", "unknown tool '${call.call}'", path.key("call").value)
            return
        }
        val tool = registered.tool
        if (tool.kind !in kinds) {
            val expected = kinds.joinToString(" or ") { it.key }
            val message = "'${tool.id}' is a ${tool.kind.key} tool; expected $expected"
            out += ValidationIssue(Severity.ERROR, "plan-call", message, path.key("call").value)
        }
        val argsPath = path.key("args")
        val declared = !registered.isImplicitBuiltin || registered.builtin?.params != null
        for ((name, value) in call.args) {
            val spec = tool.params[name]
            if (spec == null) {
                if (declared) {
                    val message = "'${tool.id}' has no param '$name'"
                    out += ValidationIssue(Severity.ERROR, "plan-args", message, argsPath.key(name).value)
                }
                continue
            }
            val said = SaidTimes.of(spec, value as? JsonObject)
            if (said != null) {
                if (!SaidTimes.isTime(said, spec)) {
                    val message = "$name: '$said' does not say a ${spec.type.name.lowercase()}"
                    out += ValidationIssue(Severity.ERROR, "plan-args", message, argsPath.key(name).value)
                }
                continue
            }
            checks.json(value, names, argsPath.key(name), "plan-template")
            val isTemplate = value is JsonPrimitive && value.isString && !Template.isPlain(value.content)
            if (!isTemplate && value !is JsonObject && !(spec.type.slotType.isEntity && value is JsonPrimitive)) {
                ValueChecks.check(spec, value, listIds(registered.pack, spec.list))?.let {
                    out += ValidationIssue(Severity.ERROR, "plan-args", "$name: $it", argsPath.key(name).value)
                }
            }
        }
        for ((name, spec) in tool.params) {
            if (spec.required && spec.default == null && name !in call.args && !(asks && spec.ask != null)) {
                val message = "'${tool.id}' needs '$name'"
                out += ValidationIssue(Severity.ERROR, "plan-args", message, argsPath.value)
            }
        }
    }

    private fun listIds(pack: io.github.efrul.ozersheli.skills.Pack?, list: String?): Set<String>? {
        if (list == null) return null
        val entries = pack?.let { registry.lexiconFor(it.id).lists[list] } ?: registry.globalLexicon.lists[list]
        return entries?.map { it.id }?.toSet()
    }

    private companion object {
        val ACTIONS = setOf(ToolKind.ACTION, ToolKind.QUERY)
        val RESERVED = setOf("now", "trigger", "result")
    }
}
