package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Repeat
import io.github.efrul.ozersheli.nlu.Source
import io.github.efrul.ozersheli.skills.EngineVersion
import io.github.efrul.ozersheli.skills.OnError
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/*
 * The plan IR, ozer-plan/1 (docs/skills-system/plan-ir.md, schemas/ozer-plan.schema.json): what the NLU produced,
 * as data that can be shown, confirmed, stored as an automation, validated and run.
 */

enum class PlanKind(val key: String) {
    /** Runs now. */
    IMMEDIATE("immediate"),

    /** Saved; runs when its trigger fires. */
    AUTOMATION("automation"),
}

enum class ConfirmOption(val key: String) {
    /** As the tools' `confirm` policies say. */
    AUTO("auto"),
    ALWAYS("always"),

    /** Only for automations the user already approved. */
    NEVER("never"),
}

/** How often an automation runs: once, every time, or a number of times. */
sealed interface RepeatOption {
    data object Once : RepeatOption

    data object Always : RepeatOption

    data class Times(val times: Int) : RepeatOption

    /** Whether it runs a single time: [Once], or [Times] of one, which an event keeps ("בפעם הבאה שמגיעים הביתה"). */
    val single: Boolean get() = this == Once || this == Times(1)
}

/** A call of a tool or builtin with arguments: literal JSON values or `{templates}`. */
data class PlanCall(val call: String, val args: Map<String, JsonElement> = emptyMap())

/** The `conditions` tree: `all`, `any`, `not`, or a call of a `condition` tool. */
sealed interface ConditionNode {
    data class All(val items: List<ConditionNode>) : ConditionNode

    data class AnyOf(val items: List<ConditionNode>) : ConditionNode

    data class Not(val item: ConditionNode) : ConditionNode

    data class Call(val call: PlanCall) : ConditionNode

    /** Every call in the tree, depth first. */
    fun calls(): List<PlanCall> = when (this) {
        is All -> items.flatMap { it.calls() }
        is AnyOf -> items.flatMap { it.calls() }
        is Not -> item.calls()
        is Call -> listOf(call)
    }
}

/** The conditions a plan's tree is made of, which all have to hold: each is a row of its own in the editor. */
fun ConditionNode?.parts(): List<ConditionNode> = when (this) {
    null -> emptyList()
    is ConditionNode.All -> items
    else -> listOf(this)
}

/** One tree that holds when all of these do; null when there are none. The other way of [parts]. */
fun List<ConditionNode>.together(): ConditionNode? = if (size < 2) firstOrNull() else ConditionNode.All(this)

/**
 * One step. [id] is unique in the plan; later templates and conditions read its result as `{id.field}`, or as
 * `{alias.field}` when [alias] (`as`) is set. [condition] (`if`) is an [Expression]; a false condition skips the step.
 */
data class PlanStep(
    val id: String,
    val call: String,
    val args: Map<String, JsonElement> = emptyMap(),
    val condition: String? = null,
    val alias: String? = null,
    val onError: OnError = OnError.STOP,
)

data class PlanOptions(
    val confirm: ConfirmOption = ConfirmOption.AUTO,
    val repeat: RepeatOption = RepeatOption.Once,
    /** Minimum time between two runs of an automation, ISO-8601 (`PT10M`). */
    val cooldown: String? = null,
)

/** Where a plan came from: the utterance, the engine (`rules@0.1.0`) and the score. */
data class PlanSource(val utterance: String? = null, val engine: String? = null, val score: Double? = null)

/** A plan in the ozer-plan/1 IR. */
data class Plan(
    val steps: List<PlanStep>,
    val kind: PlanKind = PlanKind.IMMEDIATE,
    val trigger: PlanCall? = null,
    val conditions: ConditionNode? = null,
    val options: PlanOptions = PlanOptions(),
    val source: PlanSource? = null,
) {
    val ir: String get() = IR

    /** Ids of the tools the plan calls: trigger, conditions, then steps. */
    val toolIds: List<String>
        get() = listOfNotNull(trigger?.call) + conditions?.calls().orEmpty().map { it.call } + steps.map { it.call }

    companion object {
        const val IR = "ozer-plan/1"
    }
}

/** A plan that is not valid JSON of the ozer-plan/1 shape. [path] is a JSONPath-like location. */
class PlanFormatException(message: String, val path: String) : Exception("$path: $message")

/** Reads and writes plans as JSON (docs/skills-system/plan-ir.md §2). Null and default fields are left out. */
object PlanJson {
    private val json = Json { prettyPrint = true }

    fun encode(plan: Plan, pretty: Boolean = false): String =
        if (pretty) json.encodeToString(JsonElement.serializer(), toJson(plan)) else toJson(plan).toString()

    fun toJson(plan: Plan): JsonObject = buildJsonObject {
        put("ir", Plan.IR)
        put("kind", plan.kind.key)
        plan.trigger?.let { put("trigger", call(it)) }
        plan.conditions?.let { put("conditions", condition(it)) }
        put("steps", JsonArray(plan.steps.map { step(it) }))
        put("options", options(plan.options))
        plan.source?.let { source ->
            put(
                "source",
                buildJsonObject {
                    source.utterance?.let { put("utterance", it) }
                    source.engine?.let { put("engine", it) }
                    source.score?.let { put("score", it) }
                },
            )
        }
    }

    /** Parses a plan; throws [PlanFormatException] with the location of the first problem. */
    fun parse(text: String): Plan {
        val element =
            try {
                Json.parseToJsonElement(text)
            } catch (e: SerializationException) {
                throw PlanFormatException("not JSON: ${e.message}", "$")
            }
        return fromJson(element)
    }

    /** [parse] for parsed JSON. Unknown keys are errors: the format is closed. */
    fun fromJson(element: JsonElement): Plan {
        val obj = element.obj("$")
        obj.only("$", PLAN_KEYS)
        val ir = obj["ir"]?.string("$.ir")
        if (ir != Plan.IR) throw PlanFormatException("`ir` must be \"${Plan.IR}\"", "$.ir")
        val kind = obj["kind"]?.string("$.kind")?.let { key ->
            PlanKind.entries.firstOrNull { it.key == key }
                ?: throw PlanFormatException("unknown kind '$key' (immediate, automation)", "$.kind")
        } ?: PlanKind.IMMEDIATE
        val steps = (obj["steps"] as? JsonArray ?: throw PlanFormatException("`steps` must be a list", "$.steps"))
            .mapIndexed { i, s -> parseStep(s, "$.steps[$i]") }
        return Plan(
            steps = steps,
            kind = kind,
            trigger = obj["trigger"]?.takeUnless { it is JsonNull }?.let { parseCall(it, "$.trigger") },
            conditions = obj["conditions"]?.takeUnless { it is JsonNull }?.let { parseCondition(it, "$.conditions") },
            options = obj["options"]?.takeUnless { it is JsonNull }?.let { parseOptions(it, "$.options") }
                ?: PlanOptions(),
            source = obj["source"]?.takeUnless { it is JsonNull }?.let { parseSource(it, "$.source") },
        )
    }

    private fun call(call: PlanCall): JsonObject = buildJsonObject {
        put("call", call.call)
        if (call.args.isNotEmpty()) put("args", JsonObject(call.args))
    }

    private fun condition(node: ConditionNode): JsonElement = when (node) {
        is ConditionNode.All -> buildJsonObject { put("all", JsonArray(node.items.map { condition(it) })) }
        is ConditionNode.AnyOf -> buildJsonObject { put("any", JsonArray(node.items.map { condition(it) })) }
        is ConditionNode.Not -> buildJsonObject { put("not", condition(node.item)) }
        is ConditionNode.Call -> call(node.call)
    }

    private fun step(step: PlanStep): JsonObject = buildJsonObject {
        put("id", step.id)
        put("call", step.call)
        if (step.args.isNotEmpty()) put("args", JsonObject(step.args))
        step.condition?.let { put("if", it) }
        step.alias?.let { put("as", it) }
        if (step.onError == OnError.CONTINUE) put("onError", "continue")
    }

    private fun options(options: PlanOptions): JsonObject = buildJsonObject {
        put("confirm", options.confirm.key)
        when (val repeat = options.repeat) {
            RepeatOption.Once -> put("repeat", "once")
            RepeatOption.Always -> put("repeat", "always")
            is RepeatOption.Times -> put("repeat", buildJsonObject { put("times", repeat.times) })
        }
        options.cooldown?.let { put("cooldown", it) }
    }

    private fun parseStep(element: JsonElement, path: String): PlanStep {
        val obj = element.obj(path)
        obj.only(path, STEP_KEYS)
        val onError = obj["onError"]?.string("$path.onError")?.let { key ->
            OnError.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
                ?: throw PlanFormatException("onError must be stop or continue", "$path.onError")
        } ?: OnError.STOP
        return PlanStep(
            id = obj["id"]?.string("$path.id") ?: throw PlanFormatException("a step needs an `id`", path),
            call = obj["call"]?.string("$path.call") ?: throw PlanFormatException("a step needs `call`", path),
            args = obj["args"]?.let { args(it, "$path.args") }.orEmpty(),
            condition = obj["if"]?.takeUnless { it is JsonNull }?.string("$path.if"),
            alias = obj["as"]?.takeUnless { it is JsonNull }?.string("$path.as"),
            onError = onError,
        )
    }

    private fun parseCall(element: JsonElement, path: String): PlanCall {
        val obj = element.obj(path)
        obj.only(path, CALL_KEYS)
        val call = obj["call"]?.string("$path.call") ?: throw PlanFormatException("`call` is missing", path)
        return PlanCall(call, obj["args"]?.let { args(it, "$path.args") }.orEmpty())
    }

    private fun parseCondition(element: JsonElement, path: String): ConditionNode {
        val obj = element.obj(path)
        fun list(key: String): List<ConditionNode> =
            (obj[key] as? JsonArray ?: throw PlanFormatException("`$key` must be a list", "$path.$key"))
                .mapIndexed { i, item -> parseCondition(item, "$path.$key[$i]") }
        val node = CONDITION_KEYS.filter { it in obj }
        if (node.size > 1 || (node.isNotEmpty() && obj.size > 1)) {
            throw PlanFormatException("a condition has one of `all`, `any`, `not`, or a call", path)
        }
        return when {
            "all" in obj -> ConditionNode.All(list("all"))
            "any" in obj -> ConditionNode.AnyOf(list("any"))
            "not" in obj -> ConditionNode.Not(parseCondition(obj.getValue("not"), "$path.not"))
            "call" in obj -> ConditionNode.Call(parseCall(obj, path))
            else -> throw PlanFormatException("a condition needs `all`, `any`, `not` or `call`", path)
        }
    }

    private fun parseOptions(element: JsonElement, path: String): PlanOptions {
        val obj = element.obj(path)
        obj.only(path, OPTION_KEYS)
        val confirm = obj["confirm"]?.string("$path.confirm")?.let { key ->
            ConfirmOption.entries.firstOrNull { it.key == key }
                ?: throw PlanFormatException("confirm must be auto, always or never", "$path.confirm")
        } ?: ConfirmOption.AUTO
        val repeat =
            when (val value = obj["repeat"]) {
                null, JsonNull -> RepeatOption.Once

                is JsonObject -> RepeatOption.Times(
                    (value["times"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
                        ?: throw PlanFormatException("`times` must be a positive number", "$path.repeat.times"),
                )

                else -> when (value.string("$path.repeat")) {
                    "once" -> RepeatOption.Once
                    "always" -> RepeatOption.Always
                    else -> throw PlanFormatException("repeat must be once, always or {times}", "$path.repeat")
                }
            }
        return PlanOptions(confirm, repeat, obj["cooldown"]?.takeUnless { it is JsonNull }?.string("$path.cooldown"))
    }

    private fun parseSource(element: JsonElement, path: String): PlanSource {
        val obj = element.obj(path)
        obj.only(path, SOURCE_KEYS)
        return PlanSource(
            utterance = obj["utterance"]?.takeUnless { it is JsonNull }?.string("$path.utterance"),
            engine = obj["engine"]?.takeUnless { it is JsonNull }?.string("$path.engine"),
            score = (obj["score"] as? JsonPrimitive)?.doubleOrNull,
        )
    }

    private fun args(element: JsonElement, path: String): Map<String, JsonElement> =
        element as? JsonObject ?: throw PlanFormatException("`args` must be an object", path)

    private fun JsonElement.obj(path: String): JsonObject =
        this as? JsonObject ?: throw PlanFormatException("expected an object", path)

    private fun JsonObject.only(path: String, keys: Set<String>) {
        val unknown = this.keys.firstOrNull { it !in keys } ?: return
        throw PlanFormatException("unknown key '$unknown'", "$path.$unknown")
    }

    private val PLAN_KEYS = setOf("ir", "kind", "trigger", "conditions", "steps", "options", "source")
    private val STEP_KEYS = setOf("id", "call", "args", "if", "as", "onError")
    private val CALL_KEYS = setOf("call", "args")
    private val CONDITION_KEYS = listOf("all", "any", "not")
    private val OPTION_KEYS = setOf("confirm", "repeat", "cooldown")
    private val SOURCE_KEYS = setOf("utterance", "engine", "score")

    private fun JsonElement.string(path: String): String =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?: throw PlanFormatException("expected a string", path)
}

/** Turns NLU results into plans: one step per interpretation, slot values in plan-argument form. */
object PlanBuilder {
    /** A one-step immediate plan. */
    fun single(interpretation: Interpretation, utterance: String? = null): Plan = Plan(
        steps = listOf(step("s1", interpretation)),
        source = source(utterance, interpretation.source, interpretation.score),
    )

    /** A sequence, an immediate condition or an automation, from a compound reading. A negated condition is a `not`. */
    fun compound(compound: CompoundInterpretation, utterance: String? = null): Plan {
        val conditions = compound.conditions.map { condition ->
            val call = ConditionNode.Call(PlanCall(condition.toolId, args(condition)))
            if (condition.negated) ConditionNode.Not(call) else call
        }
        val source = compound.steps.firstOrNull()?.source ?: Source.RULES
        return Plan(
            steps = compound.steps.mapIndexed { i, interpretation -> step("s${i + 1}", interpretation) },
            kind = if (compound.kind == CompoundKind.AUTOMATION) PlanKind.AUTOMATION else PlanKind.IMMEDIATE,
            trigger = compound.trigger?.let { PlanCall(it.toolId, args(it)) },
            conditions = if (conditions.size == 1) {
                conditions[0]
            } else {
                conditions.takeIf { it.isNotEmpty() }?.let {
                    ConditionNode.All(it)
                }
            },
            options = PlanOptions(
                repeat = if (compound.repeat == Repeat.ALWAYS) RepeatOption.Always else RepeatOption.Once,
            ),
            source = source(utterance, source, compound.score),
        )
    }

    /** Plan arguments of the recognized params: time `HH:mm`, date `yyyy-MM-dd`, entities `{query}`… */
    fun args(interpretation: Interpretation): Map<String, JsonElement> = ParamValues.toJson(interpretation.params)

    private fun step(id: String, interpretation: Interpretation) =
        PlanStep(id, interpretation.toolId, args(interpretation))

    private fun source(utterance: String?, source: Source, score: Double) =
        PlanSource(utterance, "${source.name.lowercase()}@${EngineVersion.semVer}", score)
}
