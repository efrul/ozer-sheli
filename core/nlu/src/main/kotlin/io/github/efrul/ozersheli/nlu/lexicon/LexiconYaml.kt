package io.github.efrul.ozersheli.nlu.lexicon

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlException
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import com.charleskorn.kaml.YamlTaggedNode
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.VerbForms
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.readText

/**
 * Reads [Lexicon]s from YAML (docs/nlu/stage1-rules.md §2.1, `nlu-data/he/README.md`).
 *
 * [parse] accepts any of:
 * - a pack's `lexicon:` section, `lexicon: { he: { verbs, rules, fillers } }`, or a whole `pack.yaml` (its `lexicon:`
 *   section and its top-level `lists:` are read, everything else is ignored);
 * - a `he:` wrapper, or the bare keys of an `nlu-data/he` file.
 *
 * Keys: `verbs` (name → `fut`/`imp`/`inf` lists), `rules` (name → template), `fillers`, `lists`
 * (name → entries `{ id, he: [synonyms] }` or plain strings), `sequence`, `trigger`, `condition`, `repeat`, `traps`,
 * `confusions` (`"כח": 0.3` for a pair, `"ו": 0.25` for an insertion/deletion), `words` (a list, or one text with spaces
 * between the words), `places` (a list of names, or of texts with commas between the names).
 */
object LexiconYaml {
    /** The files [loadDir] reads, in order. Other files in the directory (apps.yaml, README.md) are not lexicon data. */
    val FILES: List<String> =
        listOf("verbs", "fillers", "connectors", "lexicon", "confusions", "words", "places").map { "$it.yaml" }

    /** Parses lexicon YAML; throws [IllegalArgumentException] with the YAML path on malformed input. */
    fun parse(text: String): Lexicon {
        val root = try {
            Yaml.default.parseToYamlNode(text)
        } catch (e: YamlException) {
            throw IllegalArgumentException("invalid lexicon YAML: ${e.message}", e)
        }
        val map = when (val node = root.unwrap()) {
            is YamlMap -> node
            is YamlNull -> return Lexicon()
            else -> fail(node, "a lexicon must be a map")
        }
        var lexicon = section(map)
        (map.entry("lexicon") as? YamlMap)?.let { lexicon = lexicon.merge(section(it)) }
        return lexicon
    }

    /** Reads and merges the [FILES] found in [dir] (for example `nlu-data/he`). */
    fun loadDir(dir: Path): Lexicon {
        require(dir.isDirectory()) { "lexicon directory not found: $dir" }
        var lexicon = Lexicon()
        for (name in FILES) {
            val file = dir.resolve(name)
            if (!file.exists()) continue
            val parsed = try {
                parse(file.readText())
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("$file: ${e.message}", e)
            }
            lexicon = lexicon.merge(parsed)
        }
        return lexicon
    }

    /** [loadDir] for a path string. */
    fun loadDir(dir: String): Lexicon = loadDir(Path.of(dir))

    /** Reads one lexicon file. */
    fun load(file: Path): Lexicon = parse(Files.readString(file))

    private fun section(map: YamlMap): Lexicon {
        (map.entry("he") as? YamlMap)?.let { return section(it) }
        return Lexicon(
            verbs = map.entry("verbs")?.let { verbs(it) } ?: emptyMap(),
            rules = map.entry("rules")?.let { rules(it) } ?: emptyMap(),
            fillers = map.entry("fillers")?.let { strings(it) }?.toSet() ?: emptySet(),
            leadingFillers = map.first("leading_fillers", "leadingFillers")?.let { strings(it) }?.toSet() ?: emptySet(),
            trailingFillers = map.first("trailing_fillers", "trailingFillers")?.let { strings(it) }?.toSet()
                ?: emptySet(),
            lists = map.entry("lists")?.let { lists(it) } ?: emptyMap(),
            sequenceConnectors = map.first("sequence", "sequence_connectors", "sequenceConnectors")
                ?.let { strings(it) } ?: emptyList(),
            triggerMarkers =
            map.first("trigger", "trigger_markers", "triggerMarkers")?.let { strings(it) } ?: emptyList(),
            conditionMarkers = map.first("condition", "condition_markers", "conditionMarkers")
                ?.let { strings(it) } ?: emptyList(),
            unlessMarkers = map.first("unless", "unless_markers", "unlessMarkers")?.let { strings(it) } ?: emptyList(),
            negations = map.first("negation", "negations")?.let { strings(it) } ?: emptyList(),
            traps = map.entry("traps")?.let { strings(it) }?.toSet() ?: emptySet(),
            confusions = map.entry("confusions")?.let { confusions(it) } ?: emptyMap(),
            repeatMarkers = map.first("repeat", "repeat_markers", "repeatMarkers")?.let { strings(it) } ?: emptyList(),
            recurringWords = map.first("recurring", "recurring_words", "recurringWords")?.let { strings(it) }
                ?: emptyList(),
            words = map.entry("words")?.let { strings(it) }.orEmpty().flatMap { it.split(' ', '\n') }
                .filterTo(HashSet()) { it.isNotEmpty() },
            places = map.entry("places")?.let { strings(it) }.orEmpty().flatMap { it.split(',') }.map { it.trim() }
                .filterTo(HashSet()) { it.isNotEmpty() },
        )
    }

    private fun verbs(node: YamlNode): Map<String, VerbForms> {
        val map = node.unwrap() as? YamlMap ?: fail(node, "'verbs' must map verb names to forms")
        return map.entries.entries.associate { (key, value) ->
            val forms = value.unwrap() as? YamlMap ?: fail(value, "verb '${key.content}' must have fut/imp/inf lists")
            key.content to VerbForms(
                fut = forms.entry("fut")?.let { strings(it) } ?: emptyList(),
                imp = forms.entry("imp")?.let { strings(it) } ?: emptyList(),
                inf = forms.entry("inf")?.let { strings(it) } ?: emptyList(),
            )
        }
    }

    private fun rules(node: YamlNode): Map<String, String> {
        val map = node.unwrap() as? YamlMap ?: fail(node, "'rules' must map rule names to templates")
        return map.entries.entries.associate { (key, value) ->
            val body = (value.unwrap() as? YamlScalar)?.content ?: fail(value, "rule '${key.content}' must be a string")
            key.content to body
        }
    }

    private fun lists(node: YamlNode): Map<String, List<ListEntry>> {
        val map = node.unwrap() as? YamlMap ?: fail(node, "'lists' must map list names to entries")
        return map.entries.entries.associate { (key, value) ->
            val items = value.unwrap() as? YamlList ?: fail(value, "list '${key.content}' must be a list of entries")
            key.content to items.items.map { entry(it) }
        }
    }

    private fun entry(node: YamlNode): ListEntry = when (val n = node.unwrap()) {
        is YamlScalar -> ListEntry(n.content, listOf(n.content))

        is YamlMap -> {
            val id = (n.entry("id")?.unwrap() as? YamlScalar)?.content ?: fail(n, "a list entry needs an 'id'")
            val synonyms = listOfNotNull(n.entry("he"), n.entry("synonyms"), n.entry("en")).flatMap { strings(it) }
            ListEntry(id, synonyms.distinct())
        }

        else -> fail(n, "a list entry must be a string or a map with 'id'")
    }

    private fun confusions(node: YamlNode): Map<String, Double> {
        val map = node.unwrap() as? YamlMap ?: fail(node, "'confusions' must be a map")
        val out = LinkedHashMap<String, Double>()
        for ((key, value) in map.entries) {
            when (val v = value.unwrap()) {
                is YamlScalar -> out[key.content] =
                    v.content.toDoubleOrNull() ?: fail(v, "a confusion cost must be a number")

                is YamlMap -> out += confusions(v)

                // grouped: { pairs: {...}, indels: {...} }
                else -> fail(v, "a confusion cost must be a number")
            }
        }
        return out
    }

    private fun strings(node: YamlNode): List<String> = when (val n = node.unwrap()) {
        is YamlList -> n.items.map { item ->
            (item.unwrap() as? YamlScalar)?.content ?: fail(item, "expected a string")
        }

        is YamlScalar -> listOf(n.content)

        is YamlNull -> emptyList()

        else -> fail(n, "expected a list of strings")
    }

    private fun YamlMap.entry(key: String): YamlNode? =
        entries.entries.firstOrNull { it.key.content == key }?.value?.takeUnless { it.unwrap() is YamlNull }

    private fun YamlMap.first(vararg keys: String): YamlNode? = keys.firstNotNullOfOrNull { entry(it) }

    private fun YamlNode.unwrap(): YamlNode = if (this is YamlTaggedNode) innerNode.unwrap() else this

    private fun fail(node: YamlNode, reason: String): Nothing =
        throw IllegalArgumentException("$reason (at ${node.path.toHumanReadableString()})")
}
