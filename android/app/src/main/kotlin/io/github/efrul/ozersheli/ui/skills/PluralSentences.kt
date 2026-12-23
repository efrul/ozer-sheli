package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.skills.SkillRegistry

/**
 * Puts a request in the plural, the way the app writes requests ("תזכירו לי…", ADR-0011): a pack's examples are in the
 * masculine ("תזכיר לי…") or in the feminine, and the skills screen shows them to everyone. The first word, when it is a
 * verb in one of them, becomes its plural from the lexicons, which list the future and the imperative of each verb as
 * masculine, feminine and plural (nlu-data/he/verbs.yaml, and the verbs that packs add); "אתה" and the verb after it
 * become plural too. Only the first word, where the request is: further on, the same letters are often another word ("מי
 * התקשר אליי", "האוטובוס הבא"). The result is only a candidate: the skills screen shows it only when it passes the pack's
 * test like the example did ([SkillsCatalog.build]).
 */
class PluralSentences(lexicons: List<Lexicon>) {
    constructor(registry: SkillRegistry) :
        this(listOf(registry.globalLexicon) + registry.packs.map { registry.packLexicon(it.pack.id) })

    private val plurals: Map<String, String> = buildMap {
        // Only lists that are whole triples; a pack may have added single forms to a verb.
        val triples = lexicons.flatMap { it.verbs.values }.flatMap { listOf(it.fut, it.imp) }
            .filter { it.size % 3 == 0 }.flatMap { it.chunked(3) }
        for ((masculine, _, plural) in triples) putIfAbsent(masculine, plural)
        for ((_, feminine, plural) in triples) putIfAbsent(feminine, plural)
    }

    /** [text] with its request in the plural; [text] itself when it has none. */
    fun of(text: String): String {
        var result = text
        for ((singular, plural) in PHRASES) result = result.replace(singular, plural)
        val bare = result.substringBefore(' ').trimEnd(*PUNCTUATION)
        val plural = plurals[bare] ?: return result
        return plural + result.removePrefix(bare)
    }

    private companion object {
        val PUNCTUATION = charArrayOf('?', '!', '.', ',')

        /** Addressing the assistant as "you", in either gender, longest first. */
        val PHRASES = listOf(
            "אתה יודע" to "אתם יודעים",
            "את יודעת" to "אתם יודעים",
            "אתה יכול" to "אתם יכולים",
            "את יכולה" to "אתם יכולים",
            "אתה" to "אתם",
        ).map { (singular, plural) -> Regex("(?<![א-ת])$singular(?![א-ת])") to plural }
    }
}
