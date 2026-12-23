package io.github.efrul.ozersheli.nlu.lattice

import io.github.efrul.ozersheli.nlu.match.PlaceNames
import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer

/**
 * Writes apart words that were typed or heard together ("תעלואת העוצמה" → "תעלו את העוצמה", "תכבהאתהפנס" →
 * "תכבה את הפנס"), for a second reading of the request (docs/nlu/stage1-rules.md §1.3). The lattice splits such a
 * word too, but a typed slot ends only between words, so a verb that carries a slot value ("תעלו" → up) is read only
 * when it stands apart.
 *
 * A word is split only when it is not known as it is, is at least [MIN_WORD] letters long, and every part is a known
 * word (the last may carry proclitics: "ה" + "פנס"); two parts are preferred over three, and a longer first part over a
 * shorter one. A word of a place that is known is one word: "לאשדוד" is no "לא שדוד".
 */
internal class Respacer(private val vocabulary: Vocabulary, private val places: PlaceNames = PlaceNames.NONE) {
    /** [text] with its glued words written apart, or null when no word needed it. */
    fun respace(text: String): String? {
        var changed = false
        val out = text.split(' ').joinToString(" ") { word ->
            split(word)?.also { changed = true } ?: word
        }
        return if (changed) out else null
    }

    private fun split(word: String): String? {
        val start = word.indexOfFirst { HebrewLetters.isHebrewLetter(it) }
        if (start < 0) return null
        val end = word.indexOfLast { HebrewLetters.isHebrewLetter(it) } + 1
        val core = word.substring(start, end)
        if (core.length < MIN_WORD || !core.all { HebrewLetters.isHebrewLetter(it) }) return null
        val key = HebrewNormalizer.key(core)
        if (key.length != core.length || known(key)) return null
        val parts = twoParts(key) ?: threeParts(key) ?: return null
        var at = 0
        val written = parts.joinToString(" ") { part -> core.substring(at, at + part).also { at += part } }
        return word.substring(0, start) + written + word.substring(end)
    }

    /** Part lengths of [key] as two known words, the longest first part first. */
    private fun twoParts(key: String): List<Int>? {
        for (k in key.length - MIN_PART downTo MIN_PART) {
            if (vocabulary.isKnown(key.substring(0, k)) && knownWithProclitics(key.substring(k))) {
                return listOf(k, key.length - k)
            }
        }
        return null
    }

    private fun threeParts(key: String): List<Int>? {
        for (k in key.length - 2 * MIN_PART downTo MIN_PART) {
            if (!vocabulary.isKnown(key.substring(0, k))) continue
            val rest = key.substring(k)
            for (m in rest.length - MIN_PART downTo MIN_PART) {
                if (vocabulary.isKnown(rest.substring(0, m)) && knownWithProclitics(rest.substring(m))) {
                    return listOf(k, m, rest.length - m)
                }
            }
        }
        return null
    }

    private fun known(key: String): Boolean = isWord(key) || HebrewLetters.PROCLITIC_STACKS.any { st ->
        key.length - st.length >= MIN_PART && key.startsWith(st) && isWord(key.substring(st.length))
    }

    private fun isWord(stem: String): Boolean = vocabulary.isKnownStem(stem) || places.hasWord(stem)

    private fun knownWithProclitics(part: String): Boolean = vocabulary.isKnown(part) ||
        HebrewLetters.PROCLITIC_STACKS.any { st ->
            part.length - st.length >= MIN_PART && part.startsWith(st) &&
                vocabulary.isKnownStem(part.substring(st.length))
        }

    private companion object {
        const val MIN_WORD = 5
        const val MIN_PART = 2
    }
}
