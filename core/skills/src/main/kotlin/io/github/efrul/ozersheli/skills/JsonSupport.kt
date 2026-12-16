package io.github.efrul.ozersheli.skills

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** JSON settings shared by packs, tests and plans: strict keys, no nulls or defaults written. */
val PackJson: Json =
    Json {
        ignoreUnknownKeys = false
        explicitNulls = false
        encodeDefaults = false
    }

/** Pretty JSON for humans (CLI output, reports). Not canonical; see [CanonicalJson]. */
val PrettyJson: Json =
    Json {
        prettyPrint = true
        explicitNulls = false
        encodeDefaults = false
    }

/** A JSONPath-like location in a document: `$.tools[0].params.time`, `$.tools[0].say['he.variants']`. */
@JvmInline
value class JsonPath(val value: String) {
    fun key(key: String): JsonPath =
        JsonPath(if (IDENTIFIER.matches(key)) "$value.$key" else "$value['${key.replace("'", "\\'")}']")

    fun index(index: Int): JsonPath = JsonPath("$value[$index]")

    override fun toString(): String = value

    companion object {
        val ROOT = JsonPath("$")
        private val IDENTIFIER = Regex("^[A-Za-z_][A-Za-z0-9_-]*$")
    }
}

/**
 * Canonical JSON (docs/skills-system/security.md): object keys sorted by UTF-16 code units at every level, no
 * whitespace, UTF-8, only the required string escapes. Numbers keep the literal text they were parsed from, so
 * `encode(parse(encode(x))) == encode(x)`. Signatures of `.ozpack` files are over these bytes.
 */
object CanonicalJson {
    fun encode(element: JsonElement): String = StringBuilder().also { write(element, it) }.toString()

    fun encodeToBytes(element: JsonElement): ByteArray = encode(element).toByteArray(Charsets.UTF_8)

    /** Re-encodes any JSON text canonically. Throws on invalid JSON. */
    fun canonicalize(json: String): String = encode(Json.parseToJsonElement(json))

    /** True when [json] is already in canonical form. */
    fun isCanonical(json: String): Boolean = runCatching { canonicalize(json) == json }.getOrDefault(false)

    private fun write(element: JsonElement, out: StringBuilder) {
        when (element) {
            is JsonNull -> out.append("null")

            is JsonPrimitive -> if (element.isString) writeString(element.content, out) else out.append(element.content)

            is JsonArray -> {
                out.append('[')
                element.forEachIndexed { i, item ->
                    if (i > 0) out.append(',')
                    write(item, out)
                }
                out.append(']')
            }

            is JsonObject -> {
                out.append('{')
                element.keys.sorted().forEachIndexed { i, key ->
                    if (i > 0) out.append(',')
                    writeString(key, out)
                    out.append(':')
                    write(element.getValue(key), out)
                }
                out.append('}')
            }
        }
    }

    private fun writeString(value: String, out: StringBuilder) {
        out.append('"')
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
            }
        }
        out.append('"')
    }
}

/** Conversions between JSON trees and plain Kotlin values (String, Long, Double, Boolean, List, Map, null). */
object JsonValues {
    fun toKotlin(element: JsonElement?): Any? = when (element) {
        null, JsonNull -> null

        is JsonPrimitive ->
            if (element.isString) {
                element.content
            } else {
                element.booleanOrNull ?: element.longOrNull ?: element.doubleOrNull ?: element.content
            }

        is JsonArray -> element.map { toKotlin(it) }

        is JsonObject -> LinkedHashMap<String, Any?>().apply { element.forEach { (k, v) -> put(k, toKotlin(v)) } }
    }

    fun fromKotlin(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Int, is Long, is Short, is Byte -> JsonPrimitive((value as Number).toLong())
        is Double -> if (value.isFinite()) JsonPrimitive(value) else JsonPrimitive(value.toString())
        is Float -> if (value.isFinite()) JsonPrimitive(value.toDouble()) else JsonPrimitive(value.toString())
        is Number -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to fromKotlin(v) })
        is Iterable<*> -> JsonArray(value.map { fromKotlin(it) })
        is Array<*> -> JsonArray(value.map { fromKotlin(it) })
        is Enum<*> -> JsonPrimitive(value.name.lowercase())
        else -> JsonPrimitive(value.toString())
    }
}
