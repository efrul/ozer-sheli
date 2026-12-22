package io.github.efrul.ozersheli.nlu.text

/**
 * What the keyboard did to the text (docs/nlu/stage1-rules.md §3.1): a QWERTY layout while meaning Hebrew (SI-1452,
 * "akuo" → "שלום"), and a finger that hit the key beside the one it meant ("שניןת" → "שניות").
 */
object KeyboardLayout {
    /** The final letters, each with the letters on the keys around it, the likely ones first. */
    private val AROUND_FINALS = mapOf('ן' to "ויח", 'ם' to "פחל", 'ך' to "לפת", 'ף' to "פל", 'ץ' to "תל")

    private val QWERTY_TO_HEBREW: Map<Char, Char> = mapOf(
        'q' to '/', 'w' to '\'', 'e' to 'ק', 'r' to 'ר', 't' to 'א', 'y' to 'ט', 'u' to 'ו', 'i' to 'ן', 'o' to 'ם',
        'p' to 'פ', 'a' to 'ש', 's' to 'ד', 'd' to 'ג', 'f' to 'כ', 'g' to 'ע', 'h' to 'י', 'j' to 'ח', 'k' to 'ל',
        'l' to 'ך', ';' to 'ף', 'z' to 'ז', 'x' to 'ס', 'c' to 'ב', 'v' to 'ה', 'b' to 'נ', 'n' to 'מ', 'm' to 'צ',
        ',' to 'ת', '.' to 'ץ',
    )

    /** Maps every QWERTY key in [text] to the Hebrew letter on the same key; other characters stay. */
    fun latinToHebrew(text: String): String = buildString(text.length) {
        for (c in text) append(QWERTY_TO_HEBREW[c.lowercaseChar()] ?: c)
    }

    /**
     * What [word] may be when it has a final letter that is not its last one. No word has, so the finger meant a key
     * beside it: "שניןת" → "שניות", "שניית", "שניחת". Empty for any other word, and when there are two such letters.
     */
    fun besideFinal(word: String): List<String> {
        val inside = word.indices.filter { it < word.length - 1 && word[it] in AROUND_FINALS }
        val at = inside.singleOrNull() ?: return emptyList()
        return AROUND_FINALS.getValue(word[at]).map { word.replaceRange(at, at + 1, it.toString()) }
    }

    /**
     * True when [text] looks like Hebrew typed on a Latin layout: it has Latin letters, no Hebrew letters,
     * no digits, and none of its words is in [knownLatinWords] (lower case).
     */
    fun looksMistyped(text: String, knownLatinWords: Set<String>): Boolean {
        var letters = 0
        for (c in text) {
            when {
                HebrewLetters.isHebrewLetter(c) || c.isDigit() -> return false
                HebrewLetters.isLatinLetter(c) -> letters++
            }
        }
        if (letters < 2) return false
        val words = text.lowercase().split(' ', '\t').map { w -> w.trim { !it.isLetter() } }.filter { it.isNotEmpty() }
        return words.none { it in knownLatinWords }
    }
}
