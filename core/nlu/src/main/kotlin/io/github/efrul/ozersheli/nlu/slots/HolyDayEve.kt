package io.github.efrul.ozersheli.nlu.slots

/**
 * "ערב" before the name of a holy day is the day before it, and no evening (docs/nlu/stage1-rules.md §4): "ערב שבת" is
 * Friday. Which day "ערב חג" or "ערב פסח" is only the Hebrew calendar knows, so the parsers read none there, and above all
 * not an hour: "כל ערב חג" is not every day at 19:00.
 */
internal object HolyDayEve {
    /** The forms of "ערב" that may be an eve. "הערב" is always this evening. */
    val WORDS: Set<String> = SlotWords.keys("ערב", "בערב", "לערב", "וערב", "ערבי", "בערבי")

    private val shabbat = SlotWords.keys("שבת", "שבתות")

    /** Names of holy days, or how they start ("ראש" alone is also a head). */
    private val names: List<List<String>> = listOf(
        "שבת", "שבתות", "חג", "החג", "חגים", "חגי", "יום טוב", "יו״ט", "ראש השנה", "ר״ה", "יום כיפור", "יום הכיפורים",
        "כיפור", "סוכות", "הושענא", "שמיני עצרת", "שמחת תורה", "חנוכה", "פורים", "פסח", "שביעי של", "שבועות",
        "ל״ג בעומר", "תשעה באב", "ט׳ באב", "ראש חודש", "ר״ח", "יום הזיכרון", "יום הזכרון", "יום העצמאות",
        "יום ירושלים", "צום", "תענית",
    ).map { name -> SlotWords.words(name).map(SlotWords::key) }

    /** The most words an hour before "בערב" has: "רבע לשמונה", "שמונה עשרים וחמש". */
    private const val HOUR_WORDS = 3

    /**
     * Whether the word at [i] of [words] is the eve of a holy day that the words after it name. After an hour it is the
     * hour's part of the day: "בשמונה בערב | שבת".
     */
    fun isAt(words: List<String>, i: Int): Boolean =
        SlotWords.key(words[i]) in WORDS && isHolyDay(words, i + 1) && !isAfterHour(words, i)

    /** Whether [words] name the eve of a holy day somewhere: "ערב פסח לשרוף חמץ". */
    fun isIn(words: List<String>): Boolean = words.indices.any { isAt(words, it) }

    /** Whether the word at [i] of [words] is the eve of Shabbat: Friday. */
    fun isOfShabbat(words: List<String>, i: Int): Boolean = isAt(words, i) && SlotWords.key(words[i + 1]) in shabbat

    /**
     * Whether [words] go on at [i] with one more holy day: "וחג" of "כל ערב שבת וחג", "או חג". The days before it are then
     * not all that was said.
     */
    fun goesOnAt(words: List<String>, i: Int): Boolean {
        val key = SlotWords.key(words.getOrNull(i) ?: return false)
        if (key == OR) return isHolyDay(words, i + 1)
        return key.startsWith(AND) && isHolyDay(listOf(key.removePrefix(AND)) + words.drop(i + 1), 0)
    }

    private fun isHolyDay(words: List<String>, i: Int): Boolean = names.any { name ->
        i + name.size <= words.size && name.indices.all { SlotWords.key(words[i + it]) == name[it] }
    }

    private fun isAfterHour(words: List<String>, i: Int): Boolean =
        (1..minOf(HOUR_WORDS, i)).any { HebrewTimes.parseClock(words, i - it, i)?.ambiguous == true }

    private const val AND = "ו"
    private val OR = SlotWords.key("או")
}
