package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.VerbForms
import io.github.efrul.ozersheli.skills.SourceFormatException
import io.github.efrul.ozersheli.skills.SourceTrees
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * Reads the global lexicon directory (`nlu-data/he`, format: nlu-data/he/README.md) into a [Lexicon]: `verbs`,
 * `rules`, `fillers`, `lists`, `traps`, `confusions` and the connectors `sequence`, `trigger`, `condition` and
 * `repeat`. It reads the same files and keys as core:nlu's `LexiconYaml.loadDir`, which replaces it once the rules
 * engine is wired in ([NluWiring]).
 */
object LexiconFiles {
    /** The files [load] reads, in order. Other files (apps.yaml, README.md) are not lexicon data. */
    val FILES: List<String> = listOf("verbs.yaml", "fillers.yaml", "connectors.yaml", "lexicon.yaml", "confusions.yaml")

    /** Reads and merges the [FILES] found in [dir]. Throws [IllegalArgumentException] naming the file on bad input. */
    fun load(dir: Path): Lexicon {
        require(dir.isDirectory()) { "lexicon directory not found: $dir" }
        var lexicon = Lexicon()
        for (name in FILES) {
            val file = dir.resolve(name)
            if (!file.isRegularFile()) continue
            val parsed = try {
                parse(file.readText())
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("$file: ${e.message}", e)
            } catch (e: SourceFormatException) {
                throw IllegalArgumentException("$file:${e.line ?: 1}: ${e.message}", e)
            }
            lexicon = lexicon.merge(parsed)
        }
        return lexicon
    }

    /** Parses one lexicon file. A `lexicon:` or `he:` section is read like the top level. */
    fun parse(text: String): Lexicon {
        val root = SourceTrees.parseYaml(text).root
        if (root is JsonNull) return Lexicon()
        val map = root as? JsonObject ?: throw IllegalArgumentException("a lexicon must be a map")
        var lexicon = section(map)
        (map["lexicon"] as? JsonObject)?.let { lexicon = lexicon.merge(section(it)) }
        return lexicon
    }

    private fun section(map: JsonObject): Lexicon {
        (map["he"] as? JsonObject)?.let { return section(it) }
        return Lexicon(
            verbs = map.entry("verbs")?.let(::verbs).orEmpty(),
            rules = map.entry("rules")?.let(::rules).orEmpty(),
            fillers = map.entry("fillers")?.let(::strings).orEmpty().toSet(),
            lists = map.entry("lists")?.let(::lists).orEmpty(),
            sequenceConnectors = map.first("sequence", "sequence_connectors", "sequenceConnectors")?.let(::strings)
                .orEmpty(),
            triggerMarkers = map.first("trigger", "trigger_markers", "triggerMarkers")?.let(::strings).orEmpty(),
            conditionMarkers = map.first("condition", "condition_markers", "conditionMarkers")?.let(::strings)
                .orEmpty(),
            traps = map.entry("traps")?.let(::strings).orEmpty().toSet(),
            confusions = map.entry("confusions")?.let(::confusions).orEmpty(),
            repeatMarkers = map.first("repeat", "repeat_markers", "repeatMarkers")?.let(::strings).orEmpty(),
        )
    }

    private fun verbs(node: JsonElement): Map<String, VerbForms> {
        val map = node as? JsonObject ?: fail("'verbs' must map verb names to forms")
        return map.mapValues { (name, value) ->
            val forms = value as? JsonObject ?: fail("verb '$name' must have fut/imp/inf lists")
            VerbForms(
                fut = forms.entry("fut")?.let(::strings).orEmpty(),
                imp = forms.entry("imp")?.let(::strings).orEmpty(),
                inf = forms.entry("inf")?.let(::strings).orEmpty(),
            )
        }
    }

    private fun rules(node: JsonElement): Map<String, String> {
        val map = node as? JsonObject ?: fail("'rules' must map rule names to templates")
        return map.mapValues { (name, value) ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail("rule '$name' must be a string")
        }
    }

    private fun lists(node: JsonElement): Map<String, List<ListEntry>> {
        val map = node as? JsonObject ?: fail("'lists' must map list names to entries")
        return map.mapValues { (name, value) ->
            val items = value as? JsonArray ?: fail("list '$name' must be a list of entries")
            items.map(::listEntry)
        }
    }

    private fun listEntry(node: JsonElement): ListEntry = when (node) {
        is JsonPrimitive -> ListEntry(node.content, listOf(node.content))

        is JsonObject -> {
            val id = (node["id"] as? JsonPrimitive)?.content ?: fail("a list entry needs an 'id'")
            val synonyms = listOfNotNull(node.entry("he"), node.entry("synonyms"), node.entry("en")).flatMap(::strings)
            ListEntry(id, synonyms.distinct())
        }

        else -> fail("a list entry must be a string or a map with 'id'")
    }

    private fun confusions(node: JsonElement): Map<String, Double> {
        val map = node as? JsonObject ?: fail("'confusions' must be a map")
        val out = LinkedHashMap<String, Double>()
        for ((key, value) in map) {
            when (value) {
                is JsonPrimitive -> out[key] = value.doubleOrNull ?: fail("a confusion cost must be a number")

                // Grouped: { pairs: {...}, indels: {...} }
                is JsonObject -> out += confusions(value)

                else -> fail("a confusion cost must be a number")
            }
        }
        return out
    }

    private fun strings(node: JsonElement): List<String> = when (node) {
        is JsonArray -> node.map { (it as? JsonPrimitive)?.content ?: fail("expected a string") }
        is JsonNull -> emptyList()
        is JsonPrimitive -> listOf(node.content)
        else -> fail("expected a list of strings")
    }

    private fun JsonObject.entry(key: String): JsonElement? = this[key]?.takeUnless { it is JsonNull }

    private fun JsonObject.first(vararg keys: String): JsonElement? = keys.firstNotNullOfOrNull { entry(it) }

    private fun fail(reason: String): Nothing = throw IllegalArgumentException(reason)
}
