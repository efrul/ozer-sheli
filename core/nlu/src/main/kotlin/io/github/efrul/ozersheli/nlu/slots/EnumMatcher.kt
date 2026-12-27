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

        /** Whether it may be written with no spaces: not with a word of one letter: "דרכים" and "הדרכה" are not "דרך ה׳". */
        val asOne: Boolean = keys.size == 1 || keys.none { it.length == 1 }
    }

    private val phrases: List<Phrase> = entries.flatMap { entry ->
        (entry.synonyms + entry.id).mapNotNull { synonym ->
            val keys = SlotWords.words(synonym).map { HebrewNormalizer.key(it) }
            if (keys.isEmpty()) null else Phrase(entry.id, keys)
        }
    }.distinctBy { it.id to it.keys }

    /** Keys of every synonym word. */
    val vocabulary: Set<String> = phrases.flatMapTo(HashSet()) { it.keys }

    /** The most words that a value is said in: those of the longest phrase, and never less than [MAX_WORDS]. */
    private val maxWords: Int = maxOf(MAX_WORDS, phrases.maxOfOrNull { it.keys.size } ?: 0)

    /** Best entry for [words] (normalized word texts), or null when none is close enough. */
    fun match(words: List<String>): EnumHit? {
        if (words.isEmpty() || words.size > maxWords) return null
        val said = Bare(words.map { HebrewNormalizer.key(it) })
        var best: EnumHit? = null
        for (phrase in phrases) {
            val p = penalty(said, phrase) ?: continue
            if (best == null || p < best.penalty) best = EnumHit(phrase.id, p)
            if (p == 0.0) break
        }
        return best
    }

    private fun penalty(said: Bare, phrase: Phrase): Double? {
        val synonym = phrase.bare
        if (said.words == synonym.words || (phrase.asOne && said.joined == synonym.joined)) return 0.0
        // Phrases of as many words are compared word by word, each as loosely as its length allows: "לבית שמש" is not
        // "לבית שלי".
        if (said.words.size == synonym.words.size) {
            var total = 0.0
            for (i in said.words.indices) total += fuzzy.distance(said.words[i], synonym.words[i]) ?: return null
            return HebrewFuzzy.penaltyFor(total)
        }
        // One word written as two, or two as one, with the same letters but for a small slip: "ווי פיי" is "וויפי", and
        // "תן לי" is not "תעלי".
        if (!phrase.asOne) return null
        return fuzzy.distance(said.joined, synonym.joined)?.takeIf { it <= SMALL_SLIP }?.let(HebrewFuzzy::penaltyFor)
    }

    private companion object {
        const val MAX_WORDS = 5

        /** The most that the letters may differ when the spaces do too: a sound-alike letter, or two of ו and י. */
        const val SMALL_SLIP = 0.5

        fun stripArticle(k: String): String = if (k.length >= 3 && k[0] == 'ה') k.substring(1) else k
    }
}
