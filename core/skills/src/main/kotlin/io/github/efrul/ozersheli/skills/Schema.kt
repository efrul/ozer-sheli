package io.github.efrul.ozersheli.skills

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/*
 * A tiny closed-schema checker for JSON trees. It reports every problem with a path (instead of stopping at the first
 * one like kotlinx-serialization does), coerces YAML-typed scalars to the declared types, and allows `x-*` keys on
 * schema objects (kept in the canonical tree, dropped from the tree that is decoded into the model).
 * The shapes of the formats live in [PackSchema]; schemas/ozer-pack.schema.json mirrors them.
 */

internal sealed class Shape {
    /** What the value should be, for messages: "a string", "a list". */
    abstract val expected: String
}

internal class StringShape(
    val pattern: Regex? = null,
    val patternHint: String? = null,
    val values: List<String>? = null,
    val nonEmpty: Boolean = false,
) : Shape() {
    override val expected: String get() = "a string"
}

internal object BooleanShape : Shape() {
    override val expected: String get() = "a boolean (true or false)"
}

internal class IntegerShape(val min: Long? = null, val max: Long? = null) : Shape() {
    override val expected: String get() = "an integer"
}

internal object AnyShape : Shape() {
    override val expected: String get() = "a value"
}

internal class Field(val shape: Shape, val required: Boolean = false)

internal class ObjectShape(
    val typeName: String,
    val fields: Map<String, Field>,
    val exactlyOneOf: List<String> = emptyList(),
    val atLeastOneOf: List<String> = emptyList(),
) : Shape() {
    override val expected: String get() = "an object ($typeName)"
}

internal class MapShape(val value: Shape, val keyPattern: Regex? = null, val keyHint: String? = null) : Shape() {
    override val expected: String get() = "an object"
}

internal class ListShape(val item: Shape, val minItems: Int = 0) : Shape() {
    override val expected: String get() = "a list"
}

/** One of several shapes, chosen by the JSON kind of the value: scalar, object or list. */
internal class UnionShape(
    val scalar: Shape? = null,
    val obj: Shape? = null,
    val list: Shape? = null,
    override val expected: String,
) : Shape()

/** A schema problem. Blocking problems prevent decoding the tree into the model. */
internal class SchemaIssue(val path: String, val message: String, val blocking: Boolean)

/**
 * @property canonical the tree with types coerced and `x-*` keys kept (the content of `pack.json`).
 * @property decodable the same tree without `x-*` keys, ready for [PackJson].
 */
internal class SchemaResult(val canonical: JsonElement?, val decodable: JsonElement?, val issues: List<SchemaIssue>) {
    val isDecodable: Boolean get() = canonical != null && issues.none { it.blocking }
}

internal object SchemaChecker {
    fun check(root: JsonElement, shape: Shape): SchemaResult {
        val issues = mutableListOf<SchemaIssue>()
        val out = Walker(issues).walk(root, shape, JsonPath.ROOT)
        return SchemaResult(out?.first, out?.second, issues)
    }
}

private class Walker(private val issues: MutableList<SchemaIssue>) {
    private fun issue(path: JsonPath, message: String, blocking: Boolean = true) {
        issues += SchemaIssue(path.value, message, blocking)
    }

    /** Returns the (canonical, decodable) versions of [element], or null when it cannot be used. */
    fun walk(element: JsonElement, shape: Shape, path: JsonPath): Pair<JsonElement, JsonElement>? = when (shape) {
        is AnyShape -> element to element
        is StringShape -> string(element, shape, path)?.let { it to it }
        is BooleanShape -> boolean(element, path)?.let { it to it }
        is IntegerShape -> integer(element, shape, path)?.let { it to it }
        is ObjectShape -> obj(element, shape, path)
        is MapShape -> map(element, shape, path)
        is ListShape -> list(element, shape, path)
        is UnionShape -> union(element, shape, path)
    }

    private fun describe(element: JsonElement): String = when (element) {
        is JsonNull -> "null"
        is JsonPrimitive -> if (element.isString) "the text '${element.content.take(40)}'" else element.content
        is JsonArray -> "a list"
        is JsonObject -> "an object"
    }

    private fun string(element: JsonElement, shape: StringShape, path: JsonPath): JsonPrimitive? {
        if (element !is JsonPrimitive || element is JsonNull) {
            issue(path, "expected ${shape.expected}, got ${describe(element)}")
            return null
        }
        val value = element.content
        if (shape.values != null && value !in shape.values) {
            issue(path, "must be one of: ${shape.values.joinToString(", ")} (got '${value.take(40)}')")
            return null
        }
        if (shape.nonEmpty && value.isBlank()) issue(path, "must not be empty", blocking = false)
        if (shape.pattern != null && value.isNotEmpty() && !shape.pattern.matches(value)) {
            issue(
                path,
                "'${value.take(60)}' is not ${shape.patternHint ?: "valid (${shape.pattern.pattern})"}",
                blocking = false,
            )
        }
        return JsonPrimitive(value)
    }

    private fun boolean(element: JsonElement, path: JsonPath): JsonPrimitive? {
        val value = (element as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull
        if (value == null) {
            issue(path, "expected ${BooleanShape.expected}, got ${describe(element)}")
            return null
        }
        return JsonPrimitive(value)
    }

    private fun integer(element: JsonElement, shape: IntegerShape, path: JsonPath): JsonPrimitive? {
        val value = (element as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toLongOrNull()
        if (value == null) {
            issue(path, "expected ${shape.expected}, got ${describe(element)}")
            return null
        }
        if ((shape.min != null && value < shape.min) || (shape.max != null && value > shape.max)) {
            issue(path, "must be between ${shape.min ?: "-∞"} and ${shape.max ?: "∞"} (got $value)", blocking = false)
        }
        return JsonPrimitive(value)
    }

    private fun obj(element: JsonElement, shape: ObjectShape, path: JsonPath): Pair<JsonElement, JsonElement>? {
        if (element !is JsonObject) {
            issue(path, "expected ${shape.expected}, got ${describe(element)}")
            return null
        }
        val canonical = LinkedHashMap<String, JsonElement>()
        val decodable = LinkedHashMap<String, JsonElement>()
        var ok = true
        for ((key, value) in element) {
            val childPath = path.key(key)
            if (key.startsWith("x-")) {
                canonical[key] = value
                continue
            }
            val field = shape.fields[key]
            if (field == null) {
                val hint = closest(key, shape.fields.keys)?.let { " (did you mean '$it'?)" }.orEmpty()
                issue(childPath, "unknown key '$key' in ${shape.typeName}$hint")
                ok = false
                continue
            }
            if (value is JsonNull) continue // null means "not set"
            val out = walk(value, field.shape, childPath)
            if (out == null) {
                ok = false
            } else {
                canonical[key] = out.first
                decodable[key] = out.second
            }
        }
        for ((key, field) in shape.fields) {
            if (field.required && (element[key] == null || element[key] is JsonNull)) {
                issue(path, "missing required key '$key' in ${shape.typeName}")
                ok = false
            }
        }
        if (shape.exactlyOneOf.isNotEmpty()) {
            val present = shape.exactlyOneOf.filter { element[it] != null && element[it] !is JsonNull }
            if (present.size != 1) {
                val found = if (present.isEmpty()) "none" else present.joinToString(", ")
                issue(path, "exactly one of ${shape.exactlyOneOf.joinToString(", ")} is required (found: $found)")
                ok = false
            }
        }
        if (shape.atLeastOneOf.isNotEmpty() &&
            shape.atLeastOneOf.none { element[it] != null && element[it] !is JsonNull }
        ) {
            issue(path, "at least one of ${shape.atLeastOneOf.joinToString(", ")} is required")
            ok = false
        }
        return if (ok) JsonObject(canonical) to JsonObject(decodable) else null
    }

    private fun map(element: JsonElement, shape: MapShape, path: JsonPath): Pair<JsonElement, JsonElement>? {
        if (element !is JsonObject) {
            issue(path, "expected ${shape.expected}, got ${describe(element)}")
            return null
        }
        val canonical = LinkedHashMap<String, JsonElement>()
        val decodable = LinkedHashMap<String, JsonElement>()
        var ok = true
        for ((key, value) in element) {
            val childPath = path.key(key)
            if (shape.keyPattern != null && !shape.keyPattern.matches(key)) {
                issue(childPath, "'$key' is not ${shape.keyHint ?: "a valid name"}", blocking = false)
            }
            val out = walk(value, shape.value, childPath)
            if (out == null) {
                ok = false
            } else {
                canonical[key] = out.first
                decodable[key] = out.second
            }
        }
        return if (ok) JsonObject(canonical) to JsonObject(decodable) else null
    }

    private fun list(element: JsonElement, shape: ListShape, path: JsonPath): Pair<JsonElement, JsonElement>? {
        if (element !is JsonArray) {
            issue(path, "expected ${shape.expected}, got ${describe(element)}")
            return null
        }
        if (element.size < shape.minItems) {
            issue(
                path,
                "must have at least ${shape.minItems} item${if (shape.minItems == 1) "" else "s"}",
                blocking = false,
            )
        }
        val canonical = ArrayList<JsonElement>()
        val decodable = ArrayList<JsonElement>()
        var ok = true
        element.forEachIndexed { i, item ->
            val out = walk(item, shape.item, path.index(i))
            if (out == null) {
                ok = false
            } else {
                canonical += out.first
                decodable += out.second
            }
        }
        return if (ok) JsonArray(canonical) to JsonArray(decodable) else null
    }

    private fun union(element: JsonElement, shape: UnionShape, path: JsonPath): Pair<JsonElement, JsonElement>? {
        val chosen =
            when (element) {
                is JsonNull -> null
                is JsonPrimitive -> shape.scalar
                is JsonObject -> shape.obj
                is JsonArray -> shape.list
            }
        if (chosen == null) {
            issue(path, "expected ${shape.expected}, got ${describe(element)}")
            return null
        }
        return walk(element, chosen, path)
    }

    private fun closest(key: String, candidates: Collection<String>): String? = candidates
        .map { it to editDistance(key.lowercase(), it.lowercase()) }
        .filter { (_, d) -> d <= 2 }
        .minByOrNull { (_, d) -> d }
        ?.first

    private fun editDistance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return previous[b.length]
    }
}
