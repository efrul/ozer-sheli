package io.github.efrul.ozersheli.skills

import com.charleskorn.kaml.EmptyYamlDocumentException
import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlException
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import com.charleskorn.kaml.YamlTaggedNode
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral

/** A source document (YAML or JSON) as a JSON tree, with the line of each node when known (YAML only). */
class SourceTree(val root: JsonElement, private val lines: Map<String, Int> = emptyMap()) {
    /** 1-based line of [path], or of its closest ancestor with a known line. */
    fun lineOf(path: String): Int? {
        var current: String? = path
        while (current != null) {
            lines[current]?.let { return it }
            current = parentPath(current)
        }
        return null
    }

    private fun parentPath(path: String): String? = when {
        path == "$" -> null
        path.endsWith("']") -> path.substring(0, path.lastIndexOf("['"))
        path.endsWith("]") -> path.substring(0, path.lastIndexOf('['))
        else -> path.lastIndexOf('.').let { if (it > 0) path.substring(0, it) else "$" }
    }
}

/** The text is not valid YAML or JSON. */
class SourceFormatException(message: String, val line: Int? = null, val column: Int? = null) : Exception(message)

/**
 * Parses pack sources into JSON trees.
 *
 * YAML scalars are typed like the YAML 1.2 core schema, limited to JSON: plain `true`/`false`, `null`/`~` and
 * JSON-syntax numbers become booleans, null and numbers; everything else, and every quoted or block scalar, is a
 * string. Leading zeros (`07`) stay strings. Anchors and aliases are rejected by kaml's defaults.
 */
object SourceTrees {
    private val yaml = Yaml.default
    private val trueValues = setOf("true", "True", "TRUE")
    private val falseValues = setOf("false", "False", "FALSE")
    private val nullValues = setOf("", "~", "null", "Null", "NULL")
    private val jsonNumber = Regex("^-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?$")

    /** Parses YAML. Throws [SourceFormatException] with the line of the problem. */
    fun parseYaml(text: String): SourceTree {
        val node =
            try {
                yaml.parseToYamlNode(text)
            } catch (e: EmptyYamlDocumentException) {
                throw SourceFormatException("the document is empty", 1, 1)
            } catch (e: YamlException) {
                throw SourceFormatException(e.message ?: "invalid YAML", e.line, e.column)
            }
        val lines = HashMap<String, Int>()
        val sourceLines = text.split('\n')
        val root = convert(node, JsonPath.ROOT, lines, sourceLines)
        lines["$"] = 1
        return SourceTree(root, lines)
    }

    /** Parses JSON. Throws [SourceFormatException] on invalid JSON. */
    fun parseJson(text: String): SourceTree = try {
        SourceTree(Json.parseToJsonElement(text))
    } catch (e: SerializationException) {
        throw SourceFormatException(e.message?.lineSequence()?.firstOrNull() ?: "invalid JSON")
    }

    private fun convert(
        node: YamlNode,
        path: JsonPath,
        lines: MutableMap<String, Int>,
        source: List<String>,
    ): JsonElement {
        lines[path.value] = node.location.line
        return when (node) {
            is YamlNull -> JsonNull

            is YamlScalar -> scalar(node, source)

            is YamlList -> JsonArray(node.items.mapIndexed { i, item -> convert(item, path.index(i), lines, source) })

            is YamlMap -> {
                val entries = LinkedHashMap<String, JsonElement>()
                node.entries.forEach { (key, value) ->
                    entries[key.content] = convert(value, path.key(key.content), lines, source)
                }
                JsonObject(entries)
            }

            is YamlTaggedNode -> convertTagged(node, path, lines, source)
        }
    }

    private fun convertTagged(
        node: YamlTaggedNode,
        path: JsonPath,
        lines: MutableMap<String, Int>,
        source: List<String>,
    ): JsonElement {
        val tag = node.tag.substringAfterLast(':').removePrefix("!!").removePrefix("!")
        val inner = node.innerNode
        if (inner !is YamlScalar) {
            return when (tag) {
                "seq", "map" -> convert(inner, path, lines, source)

                else -> throw SourceFormatException(
                    "YAML tag '${node.tag}' is not supported",
                    node.location.line,
                    node.location.column,
                )
            }
        }
        return when (tag) {
            "str" -> JsonPrimitive(inner.content)

            "int", "float" -> {
                val resolved = resolvePlain(inner.content)
                if (resolved is JsonPrimitive && !resolved.isString && resolved !is JsonNull) {
                    resolved
                } else {
                    throw SourceFormatException(
                        "'${inner.content}' is not a number",
                        node.location.line,
                        node.location.column,
                    )
                }
            }

            "bool" ->
                when (inner.content) {
                    in trueValues -> JsonPrimitive(true)

                    in falseValues -> JsonPrimitive(false)

                    else -> throw SourceFormatException(
                        "'${inner.content}' is not a boolean",
                        node.location.line,
                        node.location.column,
                    )
                }

            "null" -> JsonNull

            else -> throw SourceFormatException(
                "YAML tag '${node.tag}' is not supported",
                node.location.line,
                node.location.column,
            )
        }
    }

    /** kaml drops the quoting style, so it is read back from the source text at the scalar's start position. */
    private fun scalar(node: YamlScalar, source: List<String>): JsonElement =
        if (isQuotedOrBlock(node, source)) JsonPrimitive(node.content) else resolvePlain(node.content)

    private fun isQuotedOrBlock(node: YamlScalar, source: List<String>): Boolean {
        val location = node.location
        val first = source.getOrNull(location.line - 1)?.getOrNull(location.column - 1) ?: return false
        return first == '"' || first == '\'' || first == '|' || first == '>'
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun resolvePlain(content: String): JsonElement {
        val number = content.removePrefix("+")
        return when {
            content in nullValues -> JsonNull
            content in trueValues -> JsonPrimitive(true)
            content in falseValues -> JsonPrimitive(false)
            jsonNumber.matches(number) -> JsonUnquotedLiteral(number)
            else -> JsonPrimitive(content)
        }
    }
}
