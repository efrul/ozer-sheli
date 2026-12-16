package io.github.efrul.ozersheli.nlu.text

/**
 * Hebrew letter classes and proclitic ("אותיות שימוש") stacks shared by the whole pipeline.
 * Spec: docs/nlu/stage1-rules.md §1.3.
 */
object HebrewLetters {
    const val GERESH: Char = '׳'
    const val GERSHAYIM: Char = '״'

    /** The seven proclitic letters: ו, ה, ב, כ, ל, מ, ש. */
    const val PROCLITIC_LETTERS: String = "והבכלמש"

    /**
     * Allowed proclitic stacks, longest first. The spec list plus a few common extras
     * (וכ, שכ, שמ, ושל, כשב, כשל, כשמ, וכשה, ושמ) that appear in speech transcripts.
     */
    val PROCLITIC_STACKS: List<String> = listOf(
        "ו", "ה", "ב", "כ", "ל", "מ", "ש",
        "וה", "וב", "ול", "ומ", "וש", "כש", "וכש", "שה", "שב", "של", "מה", "מש", "כשה", "ושה", "ושב", "ומה", "ולכש",
        "וכ", "שכ", "שמ", "ושל", "כשב", "כשל", "כשמ", "וכשה", "ושמ",
    ).distinct().sortedByDescending { it.length }

    private val stackSet: Set<String> = PROCLITIC_STACKS.toSet()

    fun isHebrewLetter(c: Char): Boolean = c in 'א'..'ת'

    fun isLatinLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

    fun isFinal(c: Char): Boolean = c == 'ך' || c == 'ם' || c == 'ן' || c == 'ף' || c == 'ץ'

    /** Maps a final letter to its regular form (ך→כ, ם→מ, ן→נ, ף→פ, ץ→צ); other characters are returned as is. */
    fun foldFinal(c: Char): Char = when (c) {
        'ך' -> 'כ'
        'ם' -> 'מ'
        'ן' -> 'נ'
        'ף' -> 'פ'
        'ץ' -> 'צ'
        else -> c
    }

    /** True when [s] is one of the allowed proclitic stacks ("ל", "וב", "כש"…). */
    fun isProcliticStack(s: String): Boolean = s in stackSet

    /** True when [s] consists only of Hebrew letters (and at least one). */
    fun isHebrewWord(s: String): Boolean = s.isNotEmpty() && s.all { isHebrewLetter(it) }
}
