package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.VerbForms
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Turns the JSON text of one language section of a pack's `lexicon:` (for Hebrew: the object under `lexicon.he`,
 * with `verbs`, `rules` and `fillers`) into a [Lexicon]. core:nlu's lexicon parser can be plugged in here; the
 * default is [MinimalLexiconParser].
 */
typealias LexiconParser = (String) -> Lexicon

/** Reads `verbs`, `rules` and `fillers`; ignores anything else. Enough to run packs without core:nlu's parser. */
object MinimalLexiconParser : LexiconParser {
    override fun invoke(sectionJson: String): Lexicon {
        val section = Json.parseToJsonElement(sectionJson) as? JsonObject ?: return Lexicon()
        val verbs =
            (section["verbs"] as? JsonObject)?.mapValues { (_, forms) ->
                val obj = forms as? JsonObject
                VerbForms(
                    fut = strings(obj?.get("fut")),
                    imp = strings(obj?.get("imp")),
                    inf = strings(obj?.get("inf")),
                )
            }.orEmpty()
        val rules = (section["rules"] as? JsonObject)?.mapValues { (_, v) ->
            (v as? JsonPrimitive)?.content.orEmpty()
        }.orEmpty()
        val fillers = strings(section["fillers"]).toSet()
        return Lexicon(verbs = verbs, rules = rules, fillers = fillers)
    }

    private fun strings(element: JsonElement?): List<String> =
        (element as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
}

/** Names a lexicon defines, for static checks of `~verb`, `<rule>` and enum list references. */
data class LexiconNames(
    val verbs: Set<String> = emptySet(),
    val rules: Set<String> = emptySet(),
    val lists: Set<String> = emptySet(),
) {
    operator fun plus(other: LexiconNames): LexiconNames = LexiconNames(
        verbs + other.verbs,
        rules + other.rules,
        lists + other.lists,
    )

    companion object {
        val EMPTY = LexiconNames()

        fun of(lexicon: Lexicon): LexiconNames =
            LexiconNames(lexicon.verbs.keys, lexicon.rules.keys, lexicon.lists.keys)
    }
}

/** Lexicon helpers for packs. */
object PackLexicons {
    /** Key of a pack enum list in the merged lexicon: `<packId>/<name>`. */
    fun listKey(packId: String, name: String): String = "$packId/$name"

    /** Canonical JSON of the `lexicon.<lang>` section, or null when the pack has none. */
    fun sectionJson(pack: Pack, language: String = "he"): String? =
        (pack.lexicon?.get(language) as? JsonObject)?.let { CanonicalJson.encode(it) }

    /** Verb names defined by the pack (raw, without any parser). */
    fun verbNames(pack: Pack, language: String = "he"): Set<String> = sectionKeys(pack, language, "verbs")

    /** Rule names defined by the pack. */
    fun ruleNames(pack: Pack, language: String = "he"): Set<String> = sectionKeys(pack, language, "rules")

    /** Rule definitions of the pack (name → template fragment). */
    fun rules(pack: Pack, language: String = "he"): Map<String, String> =
        ((pack.lexicon?.get(language) as? JsonObject)?.get("rules") as? JsonObject)
            ?.mapValues { (_, v) -> (v as? JsonPrimitive)?.content.orEmpty() }
            .orEmpty()

    /** The pack's lexicon section through [parser], plus its enum lists under qualified keys. */
    fun lexiconOf(pack: Pack, parser: LexiconParser = MinimalLexiconParser): Lexicon {
        val base = sectionJson(pack)?.let(parser) ?: Lexicon()
        val lists = pack.lists.map { (name, items) ->
            listKey(pack.id, name) to items.map { ListEntry(it.id, it.he) }
        }.toMap()
        return base.merge(Lexicon(lists = lists))
    }

    /** Names defined by a pack (verbs, rules and its qualified lists). */
    fun names(pack: Pack): LexiconNames = LexiconNames(
        verbNames(pack),
        ruleNames(pack),
        pack.lists.keys.map {
            listKey(pack.id, it)
        }.toSet(),
    )

    private fun sectionKeys(pack: Pack, language: String, key: String): Set<String> =
        ((pack.lexicon?.get(language) as? JsonObject)?.get(key) as? JsonObject)?.keys.orEmpty()
}
