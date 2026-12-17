package io.github.efrul.ozersheli.builtins

/**
 * A small reader of Hebrew number words ("שלוש", "עשרים וחמש", "שלושת אלפים ומאתיים", "שתיים וחצי"), so the
 * calculator works without core:nlu. The app and the CLI pass core:nlu's parser instead (`HebrewNumbers::parse`),
 * which knows more forms; this one is the fallback.
 */
object HebrewNumberWords {
    private val UNITS = mapOf(
        "אפס" to 0, "אחד" to 1, "אחת" to 1, "שניים" to 2, "שנים" to 2, "שתיים" to 2, "שתים" to 2, "שני" to 2,
        "שתי" to 2, "שלושה" to 3, "שלוש" to 3, "שלושת" to 3, "שלש" to 3, "ארבעה" to 4, "ארבע" to 4, "ארבעת" to 4,
        "חמישה" to 5, "חמש" to 5, "חמשת" to 5, "שישה" to 6, "שש" to 6, "ששת" to 6, "שבעה" to 7, "שבע" to 7,
        "שבעת" to 7, "שמונה" to 8, "שמונת" to 8, "תשעה" to 9, "תשע" to 9, "תשעת" to 9, "עשרה" to 10, "עשר" to 10,
        "עשרת" to 10,
    )
    private val TENS = mapOf(
        "עשרים" to 20,
        "שלושים" to 30,
        "ארבעים" to 40,
        "חמישים" to 50,
        "שישים" to 60,
        "שבעים" to 70,
        "שמונים" to 80,
        "תשעים" to 90,
    )
    private val FRACTIONS = mapOf("חצי" to 0.5, "רבע" to 0.25, "שליש" to 1.0 / 3)

    /** The number [text] says, or null. Digits are read too ("3.5", "1,250"). */
    fun parse(text: String): Double? {
        val words = text.trim().replace('־', ' ').split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        var total = 0.0
        var current = 0.0
        var seen = false
        var lastUnit = false
        for (raw in words) {
            val word = strip(raw)
            val digits = digits(word)
            when {
                digits != null -> current += digits

                word in UNITS && lastUnit && UNITS.getValue(word) == 10 -> current += 10

                word in UNITS -> current += UNITS.getValue(word)

                word in TENS -> current += TENS.getValue(word)

                word in FRACTIONS -> current += FRACTIONS.getValue(word)

                word == "מאה" -> current += 100

                word == "מאתיים" -> current += 200

                word == "מאות" -> current = (if (current == 0.0) 1.0 else current) * 100

                word == "אלף" || word == "אלפים" -> {
                    total += (if (current == 0.0) 1.0 else current) * 1000
                    current = 0.0
                }

                word == "אלפיים" -> total += 2000

                word == "מיליון" || word == "מיליונים" -> {
                    total = (total + (if (current == 0.0) 1.0 else current)) * 1_000_000
                    current = 0.0
                }

                else -> return null
            }
            seen = true
            lastUnit = word in UNITS && UNITS.getValue(word) in 1..9
        }
        return if (seen) total + current else null
    }

    /** [words] first (core:nlu's parser when given), then digits and this reader. */
    internal fun parseNumber(text: String, words: (String) -> Double?): Double? =
        digits(text.trim()) ?: words(text) ?: parse(text)

    /** Digits with a decimal point and thousands commas: `3.5`, `1,250`, `-4`. */
    internal fun digits(text: String): Double? {
        val t = text.trim()
        if (!Regex("^-?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?$").matches(t)) return null
        return t.replace(",", "").toDoubleOrNull()
    }

    /** Drops the conjunction ו and a hyphen: "ושלוש" → "שלוש", "ו-5" → "5". */
    private fun strip(word: String): String {
        val w = word.trim(',', '.')
        if (w.length > 1 && w.startsWith("ו")) {
            val rest = w.substring(1).removePrefix("-")
            if (rest in UNITS || rest in TENS || rest in FRACTIONS || rest.startsWith("מא") || rest.startsWith("אלף") ||
                digits(rest) != null
            ) {
                return rest
            }
        }
        return w
    }
}
