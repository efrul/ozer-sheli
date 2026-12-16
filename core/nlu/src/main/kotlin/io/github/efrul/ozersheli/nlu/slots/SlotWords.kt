package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer

/** Word-level helpers shared by the slot parsers. Parsers work on normalized word texts (see [words]). */
internal object SlotWords {
    /** Normalized, tokenized words of [text] without punctuation ("ב-10" → ["ב", "10"]). */
    fun words(text: String): List<String> =
        Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT }.map { it.text }

    fun key(word: String): String = HebrewNormalizer.key(word)

    /** Keys of [words] (final letters folded, quotes removed). */
    fun keys(vararg words: String): Set<String> = words.mapTo(HashSet()) { key(it) }

    /** True for a word that is only a proclitic stack ("ב", "ל", "וב"). */
    fun isBareProclitic(word: String): Boolean = HebrewLetters.isProcliticStack(key(word)) && word.length <= 3

    /**
     * Readings of [word] with up to [maxLetters] leading proclitic letters (from [letters]) removed, shortest prefix first.
     * Only stems of 2+ letters are returned. The word itself is not included.
     */
    fun strippedReadings(word: String, letters: String = "ובלכהמ", maxLetters: Int = 2): List<String> {
        val k = key(word)
        val out = ArrayList<String>(maxLetters)
        var i = 0
        while (i < maxLetters && i < k.length - 2 && letters.indexOf(k[i]) >= 0) {
            i++
            out += k.substring(i)
        }
        return out
    }

    /** True when [word]'s key is in [set], directly or after removing leading proclitics. */
    fun matches(word: String, set: Set<String>, letters: String = "ובלכהמ"): Boolean =
        key(word) in set || strippedReadings(word, letters).any { it in set }
}
