package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.match.HebrewFuzzy
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer

/** An enum value found in text: the entry id and the fuzzy penalty (0 for an exact synonym). */
internal data class EnumHit(val id: String, val penalty: Double)

/**
 * Matches words against the synonyms of one enum list ([io.github.efrul.ozersheli.nlu.Lexicon.lists]).
 *
 * A synonym matches exactly, with the definite article added or dropped on any word ("הפנס" = "פנס"), with spaces
 * removed ("ווי פיי" = "וויפיי"), or fuzzily ([HebrewFuzzy], word by word or as one joined string).
 * The entry id itself also counts as a synonym ("wifi").
 */
internal class EnumMatcher(entries: List<ListEntry>, private val fuzzy: HebrewFuzzy) {
    /** Words as they are compared: without the article, each on its own ([words]) and with no spaces between them ([joined]). */
    private class Bare(keys: List<String>) {
        val words: List<String> = keys.map(::stripArticle)
        val joined: String = stripArticle(keys.joinToString(""))
    }

    private class Phrase(val id: String, val keys: List<String>) {
        val bare = Bare(keys)
    }

    private val phrases: List<Phrase> = entries.flatMap { entry ->
        (entry.synonyms + entry.id).mapNotNull { synonym ->
            val keys = SlotWords.words(synonym).map { HebrewNormalizer.key(it) }
            if (keys.isEmpty()) null else Phrase(entry.id, keys)
        }
    }.distinctBy { it.id to it.keys }

    /** Keys of every synonym word. */
    val vocabulary: Set<String> = phrases.flatMapTo(HashSet()) { it.keys }

    /** Best entry for [words] (normalized word texts), or null when none is close enough. */
    fun match(words: List<String>): EnumHit? {
        if (words.isEmpty() || words.size > MAX_WORDS) return null
        val said = Bare(words.map { HebrewNormalizer.key(it) })
        var best: EnumHit? = null
        for (phrase in phrases) {
            val p = penalty(said, phrase.bare) ?: continue
            if (best == null || p < best.penalty) best = EnumHit(phrase.id, p)
            if (p == 0.0) break
        }
        return best
    }

    private fun penalty(said: Bare, phrase: Bare): Double? {
        if (said.words == phrase.words || said.joined == phrase.joined) return 0.0
        var best: Double? = null
        if (said.words.size == phrase.words.size) {
            var total = 0.0
            for (i in said.words.indices) {
                val a = said.words[i]
                val b = phrase.words[i]
                if (a == b) continue
                val max = fuzzy.maxCost(a, b)
                if (max <= 0.0) {
                    total = Double.MAX_VALUE
                    break
                }
                val c = fuzzy.cost(a, b, max)
                if (c > max) {
                    total = Double.MAX_VALUE
                    break
                }
                total += c
            }
            if (total < Double.MAX_VALUE) best = HebrewFuzzy.penaltyFor(total)
        }
        if (best == null && (said.words.size > 1 || phrase.words.size > 1)) {
            val max = fuzzy.maxCost(said.joined, phrase.joined)
            if (max > 0.0) {
                val c = fuzzy.cost(said.joined, phrase.joined, max)
                if (c <= max) best = HebrewFuzzy.penaltyFor(c)
            }
        }
        return best
    }

    private companion object {
        const val MAX_WORDS = 5

        fun stripArticle(k: String): String = if (k.length >= 3 && k[0] == 'ה') k.substring(1) else k
    }
}
