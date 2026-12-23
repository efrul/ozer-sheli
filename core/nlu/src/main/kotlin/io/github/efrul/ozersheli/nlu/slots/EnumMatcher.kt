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
    private class Phrase(val id: String, val keys: List<String>) {
        /** Its letters with no spaces; null when a word of it is one letter: "דרכים" and "הדרכה" are not "דרך ה׳". */
        val joined: String? = if (keys.size > 1 && keys.any { it.length == 1 }) null else keys.joinToString("")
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
        val keys = words.map { HebrewNormalizer.key(it) }
        var best: EnumHit? = null
        for (phrase in phrases) {
            val p = penalty(keys, phrase) ?: continue
            if (best == null || p < best.penalty) best = EnumHit(phrase.id, p)
            if (p == 0.0) break
        }
        return best
    }

    private fun penalty(keys: List<String>, phrase: Phrase): Double? {
        if (keys.size == phrase.keys.size && keys.indices.all { sameWord(keys[it], phrase.keys[it]) }) return 0.0
        val joined = keys.joinToString("")
        val asOne = phrase.joined
        if (asOne != null && (joined == asOne || stripArticle(joined) == stripArticle(asOne))) return 0.0
        var best: Double? = null
        if (keys.size == phrase.keys.size) {
            var total = 0.0
            for (i in keys.indices) {
                val a = stripArticle(keys[i])
                val b = stripArticle(phrase.keys[i])
                val c = fuzzy.distance(a, b)
                if (c == null) {
                    total = Double.MAX_VALUE
                    break
                }
                total += c
            }
            if (total < Double.MAX_VALUE) best = HebrewFuzzy.penaltyFor(total)
        }
        // One word written as two, or two as one, with the same letters but for a small slip: "ווי פיי" is "וויפי", and
        // "תן לי" is not "תעלי". Phrases of as many words are compared word by word, each as loosely as its length
        // allows: "לבית שמש" is not "לבית שלי".
        if (best == null && asOne != null && keys.size != phrase.keys.size) {
            best = fuzzy.distance(stripArticle(joined), stripArticle(asOne))
                ?.takeIf { it <= SMALL_SLIP }?.let(HebrewFuzzy::penaltyFor)
        }
        return best
    }

    private fun sameWord(a: String, b: String): Boolean = a == b || stripArticle(a) == stripArticle(b)

    private fun stripArticle(k: String): String = if (k.length >= 3 && k[0] == 'ה') k.substring(1) else k

    private companion object {
        const val MAX_WORDS = 5

        /** The most that the letters may differ when the spaces do too: a sound-alike letter, or two of ו and י. */
        const val SMALL_SLIP = 0.5
    }
}
