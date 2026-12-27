package io.github.efrul.ozersheli.nlu.slots

/**
 * The number of a house said in words: "הרצל ארבע עשרה בחולון" is "הרצל 14 בחולון", which is how a maps app looks for it
 * (docs/nlu/stage1-rules.md §4).
 */
object HouseNumbers {
    /** Numbers of houses are feminine. One that starts so may be a house; "השלושה" and "שבעת" are parts of names. */
    private val FIRST = SlotWords.keys(
        "אחת", "שתיים", "שתים", "שלוש", "ארבע", "חמש", "שש", "שבע", "שמונה", "תשע", "עשר",
        "עשרים", "שלושים", "ארבעים", "חמישים", "שישים", "שבעים", "שמונים", "תשעים", "מאה", "מאתיים",
    )

    /** A number right after one of these is the name itself: "רחוב מאה שערים", "כיכר שבע". */
    private val KINDS = SlotWords.keys(
        "רחוב", "רח", "שדרות", "שד", "דרך", "סמטת", "כיכר", "ככר", "שכונת", "שכונה", "שוק", "בית", "ליד",
    )

    /** Towns with a number in their name, by the word before it. */
    private val TOWNS = mapOf(
        "באר" to setOf("שבע"),
        "קריית" to setOf("ארבע", "שמונה"),
        "קרית" to setOf("ארבע", "שמונה"),
    ).entries.associate { (word, numbers) -> SlotWords.key(word) to numbers.map(SlotWords::key).toSet() }

    /** What has a plural after its number is a name ("שבע טחנות", "מאה שערים"), but for the towns that look like one. */
    private val PLURAL_TOWNS = SlotWords.keys("ירושלים", "גבעתיים", "רחובות", "נתיבות", "שדרות", "אופקים", "סביון")

    private val HEBREW_WORD = Regex("""[א-ת][א-ת"'׳״-]+""")
    private const val LAST_HOUSE = 999.0

    /** [place] with the number of its house in digits, or as it is when it has none in words. */
    fun inDigits(place: String): String {
        val words = place.trim().split(Regex("\\s+"))
        for (i in 1 until words.size) {
            if (SlotWords.key(words[i].trimEnd(',')) !in FIRST || !isStreet(words, i)) continue
            val bare = words.map { it.trimEnd(',') }
            val number = HebrewNumbers.parsePrefix(bare, i, allowProclitic = false) ?: continue
            if (number.isFraction || number.value > LAST_HOUSE || number.value != Math.floor(number.value)) continue
            // "ארבע, חולון": the comma after it stays, and one inside it ends the address before it.
            if ((i until number.end - 1).any { words[it].endsWith(',') }) continue
            val next = bare.getOrNull(number.end)
            if (next != null && isPlural(next)) continue
            val comma = if (words[number.end - 1].endsWith(',')) "," else ""
            val house = "${number.value.toInt()}$comma"
            return (words.take(i) + house + words.drop(number.end)).joinToString(" ")
        }
        return place
    }

    /** Whether the word before [i] may be the name of a street that has houses. */
    private fun isStreet(words: List<String>, i: Int): Boolean {
        val before = words[i - 1].trimEnd(',')
        val key = SlotWords.key(before)
        if (!before.matches(HEBREW_WORD) || key in KINDS) return false
        val number = SlotWords.key(words[i].trimEnd(','))
        // Also after a letter: "לבאר שבע".
        return (SlotWords.strippedReadings(key) + key).none { TOWNS[it]?.contains(number) == true }
    }

    private fun isPlural(word: String): Boolean =
        (word.endsWith("ים") || word.endsWith("ות")) && SlotWords.key(word) !in PLURAL_TOWNS && !word.startsWith("ב")
}
