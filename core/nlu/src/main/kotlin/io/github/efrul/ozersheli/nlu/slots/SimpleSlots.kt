package io.github.efrul.ozersheli.nlu.slots

/**
 * On/off words for boolean slots: "תדליק" / "תכבה", "פעיל" / "כבוי", "כן" / "לא".
 * [parse] accepts extra words (the recognizer adds the forms of the lexicon verbs `turn_on` and `turn_off`).
 */
object HebrewBooleans {
    /** Default "on" words (keys). */
    val ON_WORDS: Set<String> = SlotWords.keys(
        "תדליק", "תדליקי", "תדליקו", "הדלק", "הדליקי", "הדליקו", "להדליק", "הדלקה", "תפעיל", "תפעילי", "תפעילו",
        "הפעל", "הפעילי", "הפעילו", "להפעיל", "הפעלה", "דלוק", "דלוקה", "פעיל", "פעילה", "מופעל", "מופעלת", "פתוח",
        "כן", "on", "true", "הפעל את", "תאפשר", "אפשר",
    )

    /** Default "off" words (keys). */
    val OFF_WORDS: Set<String> = SlotWords.keys(
        "תכבה", "תכבי", "תכבו", "כבה", "כבי", "כבו", "לכבות", "כיבוי", "תשבית", "תשביתי", "תשביתו", "השבת", "השביתי",
        "להשבית", "תנטרל", "תנטרלי", "נטרל", "לנטרל", "כבוי", "כבויה", "מכובה", "מכובית", "לא פעיל", "לא", "off",
        "false", "תסגור", "תסגרי", "סגור", "סגרי", "לסגור",
    )

    /** Parses one or two words as on (true) / off (false), or null. A leading ו or ש is ignored ("ותדליק"). */
    fun parse(text: String, extraOn: Set<String> = emptySet(), extraOff: Set<String> = emptySet()): Boolean? =
        parseWords(SlotWords.words(text), extraOn, extraOff)

    internal fun parseWords(words: List<String>, extraOn: Set<String>, extraOff: Set<String>): Boolean? {
        if (words.isEmpty() || words.size > 2) return null
        val joined = words.joinToString(" ") { SlotWords.key(it) }
        fun lookup(k: String): Boolean? = when (k) {
            in ON_WORDS, in extraOn -> true
            in OFF_WORDS, in extraOff -> false
            else -> null
        }
        lookup(joined)?.let { return it }
        if (words.size == 1) {
            val k = SlotWords.key(words[0])
            if (k.length > 2 && (k[0] == 'ו' || k[0] == 'ש')) return lookup(k.substring(1))
        }
        return null
    }

    /** Keys of every boolean word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> get() = ON_WORDS + OFF_WORDS
}

/**
 * Phone numbers: "054-1234567", "0541234567", "+972 54 123 4567", "03-1234567", "*2700", service numbers ("101"),
 * and numbers said digit by digit ("אפס חמש ארבע…") or as one number ("מאה ואחת").
 */
object PhoneNumbers {
    private val allowed = Regex("^[+*]?[\\d\\s()\\-.]+$")

    /** "כוכבית 2700" is "*2700". */
    private val STAR = SlotWords.key("כוכבית")

    private val digitWords: Map<String, Char> = buildMap {
        fun put(digit: Char, vararg words: String) = words.forEach { put(SlotWords.key(it), digit) }
        put('0', "אפס")
        put('1', "אחת", "אחד")
        put('2', "שתיים", "שתים", "שניים", "שנים")
        put('3', "שלוש", "שלושה")
        put('4', "ארבע", "ארבעה")
        put('5', "חמש", "חמישה")
        put('6', "שש", "שישה")
        put('7', "שבע", "שבעה")
        put('8', "שמונה")
        put('9', "תשע", "תשעה")
    }

    /** The number with separators removed ("+972541234567", "0541234567", "*2700"; also "כוכבית 2700"), or null. */
    fun parse(text: String): String? = parseWords(SlotWords.words(text))

    internal fun parseWords(words: List<String>): String? {
        if (words.isEmpty()) return null
        if (words.size > 1 && SlotWords.key(words[0]) == STAR) {
            val rest = words.drop(1)
            val digits = rest.joinToString("").takeIf { it.all(Char::isDigit) } ?: spoken(rest) ?: return null
            return validate("*$digits")
        }
        val joined = words.joinToString("")
        if (allowed.matches(joined)) return validate(joined)
        spoken(words)?.let { return validate(it) }
        // A service number said as one number: "מאה ואחת" (101).
        val n = HebrewNumbers.parseWords(words) ?: return null
        return if (n == kotlin.math.floor(n) && n in 100.0..199.0) n.toLong().toString() else null
    }

    /**
     * A number said one digit at a time, three digits or more ("שלוש שלוש אפס אחת", "2, 4, 6, 8" → "2468"), or null.
     * Every word is one digit, so this never reads a number said whole ("שלושים ושלוש").
     */
    internal fun digitByDigit(words: List<String>): String? {
        if (words.size < 3) return null
        val sb = StringBuilder()
        for (w in words) {
            if (w.length == 1 && w[0].isDigit()) {
                sb.append(w)
                continue
            }
            val k = SlotWords.key(w)
            val and = if (k.length > 2 && k[0] == 'ו') digitWords[k.substring(1)] else null
            sb.append(digitWords[k] ?: and ?: return null)
        }
        return sb.toString()
    }

    /**
     * A number that was written in two groups of digits, as speech recognition hears a number said in parts: "2 186",
     * "35 07". Only such that say no two numbers: after one digit or two a group of three, or one that starts with 0.
     */
    internal fun inParts(words: List<String>): String? {
        if (words.size != 2 || words.any { w -> w.length !in 1..3 || !w.all { it in '0'..'9' } }) return null
        val (first, last) = words
        val oneNumber = (first.length < 3 && last.length == 3) || (last.length == 2 && last[0] == '0')
        return (first + last).takeIf { oneNumber && first[0] != '0' }
    }

    /** Digits said one by one, possibly mixed with digit groups ("אפס חמש ארבע 123 45 67"), or null. */
    private fun spoken(words: List<String>): String? {
        val sb = StringBuilder()
        for (w in words) {
            if (w.all { it.isDigit() }) {
                sb.append(w)
                continue
            }
            val k = SlotWords.key(w)
            val d =
                digitWords[k] ?: (if (k.length > 2 && k[0] == 'ו') digitWords[k.substring(1)] else null) ?: return null
            sb.append(d)
        }
        return sb.toString()
    }

    private fun validate(joined: String): String? {
        val digits = joined.filter { it.isDigit() }
        return when {
            joined.startsWith("*") -> if (digits.length in 2..6) "*$digits" else null

            joined.startsWith("+") -> if (digits.length in 8..15) "+$digits" else null

            joined.startsWith("0") -> if (digits.length in 9..10) digits else null

            // 100, 1201 and 1221, 1-800-….
            joined.startsWith("12") && digits.length == 4 -> digits

            joined.startsWith("1") -> if (digits.length == 3 || digits.length in 7..11) digits else null

            else -> if (digits.length in 5..9) digits else null
        }
    }
}

/** Web addresses: "https://example.com", "www.ynet.co.il", "ynet.co.il". */
object Urls {
    private val re = Regex("^(https?://)?([a-z0-9-]+\\.)+[a-z]{2,}(/\\S*)?$", RegexOption.IGNORE_CASE)

    /** The address as written, or null. */
    fun parse(text: String): String? = parseWords(SlotWords.words(text))

    internal fun parseWords(words: List<String>): String? {
        if (words.size != 1) return null
        return words[0].takeIf { re.matches(it) }
    }
}
