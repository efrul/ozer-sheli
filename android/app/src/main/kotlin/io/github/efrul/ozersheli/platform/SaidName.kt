package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.data.repo.HebrewText

/**
 * Finds a thing on the phone by the name that was said for it. The same name is often written in another way there:
 * speech recognition writes "ביטלס" and "ג׳יי בי אל", and the player and the speaker have "The Beatles" and "JBL Flip 5".
 * So names are compared as they are written ([Fuzzy]), and across the two alphabets by the consonants that are heard.
 */
object SaidName {
    /** How well [said] names what is called [name], 0..1; from [MIN] on it is it. */
    fun score(said: String, name: String): Double {
        val key = HebrewText.normalize(said)
        val full = HebrewText.normalize(name)
        if (key.isEmpty() || full.isEmpty()) return 0.0
        val written = maxOf(
            Fuzzy.score(key, listOf(full)),
            Fuzzy.score(HebrewText.stripArticle(key), listOf(full, HebrewText.stripArticle(full))),
        )
        return maxOf(written, heard(key, full))
    }

    /** Those of [things] that [said] names best, all of them when several do as well; empty when none is near enough. */
    fun <T> best(said: String, things: List<T>, names: (T) -> List<String>): List<T> {
        val scored = things.map { thing -> thing to (names(thing).maxOfOrNull { score(said, it) } ?: 0.0) }
        val top = scored.maxOfOrNull { it.second } ?: return emptyList()
        return if (top < MIN) emptyList() else scored.filter { it.second >= top - CLOSE }.map { it.first }
    }

    /**
     * How well two names in different alphabets sound alike. Names in the same one are only compared as they are written:
     * without the vowels, too many Hebrew words are one.
     */
    private fun heard(said: String, name: String): Double {
        if (isHebrew(said) == isHebrew(name)) return 0.0
        val key = said.split(' ').joinToString("", transform = ::consonants)
        val words = name.split(' ').filter { it != "the" }.map(::consonants)
        val whole = words.joinToString("")
        if (key.length < 2 || whole.isEmpty()) return 0.0
        return when {
            key == whole -> SAME_SOUND
            key.length >= 3 && whole.startsWith(key) -> SOUNDS_FIRST
            key in words -> SOUNDS_WORD
            minOf(key.length, whole.length) >= MIN_NEAR -> Fuzzy.similarity(key, whole) * SAME_SOUND
            else -> 0.0
        }
    }

    private fun isHebrew(text: String): Boolean = text.any { it in 'א'..'ת' }

    /** The consonants of [word] as they sound, in Hebrew letters; digits stay: "beatles" and "ביטלס" are both "בטלס". */
    internal fun consonants(word: String): String {
        var left = word
        if (isHebrew(word)) {
            left = left.replace("וו", "ב")
        } else {
            for ((written, heard) in PAIRS) left = left.replace(written, heard)
        }
        val sounds = StringBuilder()
        left.forEachIndexed { i, letter ->
            val sound = when (letter) {
                'c' -> if (left.drop(i + 1).firstOrNull()?.let { it in SOFTENING } == true) 'ס' else 'ק'
                in SOUNDS -> SOUNDS.getValue(letter)
                in SILENT -> null
                else -> letter
            }
            if (sound != null && sounds.lastOrNull() != sound) sounds.append(sound)
        }
        return sounds.toString()
    }

    /** What is written with several Latin letters and heard as one sound, the longest first. */
    private val PAIRS = listOf(
        "tion" to "שנ", "tch" to "צ", "sch" to "ש", "sh" to "ש", "ch" to "צ", "ck" to "ק", "ph" to "פ", "th" to "ט",
        "qu" to "ק", "wh" to "", "gh" to "", "x" to "קס",
    )

    private const val SILENT = "aeiouyhwאהויע"
    private const val SOFTENING = "eiy"

    private val SOUNDS: Map<Char, Char> = mapOf(
        'b' to 'ב', 'v' to 'ב', 'd' to 'ד', 'f' to 'פ', 'p' to 'פ', 'g' to 'ג', 'j' to 'ג', 'k' to 'ק', 'q' to 'ק',
        'l' to 'ל', 'm' to 'מ', 'n' to 'נ', 'r' to 'ר', 's' to 'ס', 'z' to 'ס', 't' to 'ט',
        'ז' to 'ס', 'ת' to 'ט', 'כ' to 'ק', 'ך' to 'ק', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ',
    )

    /** The lowest score that is a match. */
    const val MIN = 0.75

    /** Scores this close are the same answer to the name. */
    private const val CLOSE = 0.015

    private const val SAME_SOUND = 0.95
    private const val SOUNDS_FIRST = 0.88
    private const val SOUNDS_WORD = 0.86

    /** Shorter names have too few consonants to be near one another by more than chance. */
    private const val MIN_NEAR = 4
}
