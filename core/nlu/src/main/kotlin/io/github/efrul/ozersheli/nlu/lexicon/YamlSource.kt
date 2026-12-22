package io.github.efrul.ozersheli.nlu.lexicon

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlPath
import com.charleskorn.kaml.YamlScalar
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads a YAML document. JSON is YAML too, and is what the app has at startup: a pack's `lexicon.he` section, and the
 * files its build prepares (ADR-0021). The JSON reader takes a small part of the time.
 */
internal object YamlSource {
    /**
     * What [read] makes of the document [text]. When [text] is JSON and [read] refuses it, it is read again as YAML, so
     * that the error says where the problem is.
     */
    fun <T> parse(text: String, read: (YamlNode) -> T): T {
        val json = if (text.startsWith("{")) jsonOrNull(text) else null
        if (json != null) {
            try {
                return read(node(json))
            } catch (_: IllegalArgumentException) {
                // Below, with the places in the text.
            }
        }
        return read(Yaml.default.parseToYamlNode(text))
    }

    private fun jsonOrNull(text: String): JsonElement? = try {
        Json.parseToJsonElement(text)
    } catch (_: SerializationException) {
        null
    }

    /** [element] as kaml reads it: a scalar is its text, and only an unquoted null is null. */
    private fun node(element: JsonElement): YamlNode = when (element) {
        is JsonNull -> YamlNull(YamlPath.root)

        is JsonPrimitive -> YamlScalar(element.content, YamlPath.root)

        is JsonArray -> YamlList(element.map { node(it) }, YamlPath.root)

        is JsonObject -> YamlMap(
            element.entries.associate { (key, value) -> YamlScalar(key, YamlPath.root) to node(value) },
            YamlPath.root,
        )
    }
}
