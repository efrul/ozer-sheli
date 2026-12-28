package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.text.HebrewLetters

/** A number found at the start of a word range. */
internal data class NumberMatch(
    val value: Double,
    /** Index after the last word used. */
    val end: Int,
    /** "חצי", "רבע", "שלושת רבעי": a bare fraction without a whole part. */
    val isFraction: Boolean = false,
)

/**
 * Hebrew numbers: digits and number words in both genders, construct forms and duals (docs/nlu/stage1-rules.md §4).
 *
 * Examples: "15" → 15, "3.5" → 3.5, "שלוש וחצי" → 3.5, "עשרים ואחת" → 21, "שתים עשרה" → 12, "מאתיים" → 200,
 * "שלושת אלפים" → 3000, "אלף ומאתיים" → 1200, "חצי" → 0.5, "שלושת רבעי" → 0.75, "שלוש נקודה חמש" → 3.5.
 * The first word may carry a proclitic ("בשמונה", "לעשר", "כעשרים").
 */
object HebrewNumbers {
    private enum class Kind {
        DIGITS,
        UNIT,
        TEN,
        HUNDRED,
        HUNDREDS,
        THOUSAND,
        THOUSANDS,
        MILLION,
        MILLIONS,
        FRACTION,
        QUARTERS,
        POINT,
    }

    private class Atom(val kind: Kind, val value: Double, val len: Int, val teenSuffix: Boolean = false)

    private val table: Map<String, Atom> = buildMap {
        fun put(kind: Kind, value: Double, vararg words: String, teen: Boolean = false) {
            for (w in words) this[SlotWords.key(w)] = Atom(kind, value, 1, teen)
        }
        put(Kind.UNIT, 0.0, "אפס")
        put(Kind.UNIT, 1.0, "אחד", "אחת")
        put(Kind.UNIT, 2.0, "שניים", "שתיים", "שני", "שתי", "שנים", "שתים")
        put(Kind.UNIT, 3.0, "שלוש", "שלושה", "שלושת", "שלש", "שלשה", "שלשת")
        put(Kind.UNIT, 4.0, "ארבע", "ארבעה", "ארבעת")
        put(Kind.UNIT, 5.0, "חמש", "חמישה", "חמשה", "חמשת", "חמישת")
        put(Kind.UNIT, 6.0, "שש", "שישה", "ששה", "ששת", "שישת")
        put(Kind.UNIT, 7.0, "שבע", "שבעה", "שבעת")
        put(Kind.UNIT, 8.0, "שמונה", "שמונת")
        put(Kind.UNIT, 9.0, "תשע", "תשעה", "תשעת")
        put(Kind.UNIT, 10.0, "עשר", "עשרה", teen = true)
        put(Kind.UNIT, 10.0, "עשרת")
        put(Kind.TEN, 20.0, "עשרים")
        put(Kind.TEN, 30.0, "שלושים", "שלשים")
        put(Kind.TEN, 40.0, "ארבעים")
        put(Kind.TEN, 50.0, "חמישים", "חמשים")
        put(Kind.TEN, 60.0, "שישים", "ששים")
        put(Kind.TEN, 70.0, "שבעים")
        put(Kind.TEN, 80.0, "שמונים")
        put(Kind.TEN, 90.0, "תשעים")
        put(Kind.HUNDRED, 100.0, "מאה")
        put(Kind.HUNDRED, 200.0, "מאתיים", "מאתים")
        put(Kind.HUNDREDS, 100.0, "מאות")
        put(Kind.THOUSAND, 1000.0, "אלף")
        put(Kind.THOUSAND, 2000.0, "אלפיים", "אלפים")
        put(Kind.MILLION, 1_000_000.0, "מיליון", "מליון")
        put(Kind.MILLION, 1_000_000_000.0, "מיליארד", "מליארד")
        put(Kind.MILLIONS, 1_000_000.0, "מיליונים", "מליונים")
        put(Kind.FRACTION, 0.5, "חצי")
        put(Kind.FRACTION, 0.25, "רבע")
        put(Kind.FRACTION, 1.0 / 3.0, "שליש")
        put(Kind.QUARTERS, 0.25, "רבעי")
        put(Kind.POINT, 0.0, "נקודה")
    }

    private val MINUS = SlotWords.key("מינוס")

    /** "אלפים" is plural after a construct number (שלושת אלפים); alone it is not a number. */
    private val thousandsPlural = SlotWords.key("אלפים")
    private val percentWords = SlotWords.keys("אחוז", "אחוזים", "אחוזי", "%")

    /**
     * Words that are a whole percentage on their own: "ווליום מקסימום" is 100%, "תעביר לחצי" is 50%. Only a percent slot
     * reads them, and only as the whole capture; as a number "חצי" is still 0.5.
     */
    private val percentAliases: Map<String, Double> = buildMap {
        for (k in SlotWords.keys("מקסימום", "מקסימלי", "מקסימלית", "מקס", "max", "מלא", "מלאה")) put(k, 100.0)
        for (k in SlotWords.keys("חצי")) put(k, 50.0)
        for (k in SlotWords.keys("מינימום", "מינימלי", "מינימלית", "min")) put(k, 0.0)
    }

    /** Positions said as ordinals. From the 11th on, Hebrew says the number ("האחד עשר", "ה-15"). */
    private val ordinals: Map<String, Int> = mapOf(
        "ראשון" to 1, "שני" to 2, "שלישי" to 3, "רביעי" to 4, "חמישי" to 5, "שישי" to 6, "ששי" to 6,
        "שביעי" to 7, "שמיני" to 8, "תשיעי" to 9, "עשירי" to 10,
    ).mapKeys { SlotWords.key(it.key) }

    /** Keys of every number word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> =
        table.keys + percentWords + percentAliases.keys + ordinals.keys + SlotWords.keys("וחצי", "ורבע", "ושליש")

    /**
     * The position an ordinal names, "ראשון" → 1 … "עשירי" → 10, also after ב, ל, ה or מ ("בעשירי", "מהראשון");
     * null for any other word. Not part of [parse]: "שלישי" is Tuesday as often as it is third, so only a day of the
     * month ([HebrewDates]) and an `integer` slot read ordinals.
     */
    fun ordinal(word: String): Int? = ordinals[SlotWords.key(word)]
        ?: SlotWords.strippedReadings(word, "בלהמ", 2).firstNotNullOfOrNull { ordinals[it] }

    private val letterValues: Map<Char, Int> = buildMap {
        "אבגדהוזחט".forEachIndexed { i, c -> put(c, i + 1) }
        "יכלמנסעפצ".forEachIndexed { i, c -> put(c, (i + 1) * 10) }
        "קרשת".forEachIndexed { i, c -> put(c, (i + 1) * 100) }
        mapOf('ך' to 20, 'ם' to 40, 'ן' to 50, 'ף' to 80, 'ץ' to 90).forEach { (c, v) -> put(c, v) }
    }

    /**
     * A number written in Hebrew letters with a geresh or gershayim, as a day of a Hebrew month is: "ג׳" → 3, "כ״ג" →
     * 23, "ט״ו" → 15, its letters from the largest down; null for any other word ("סופ״ש"). Not part of [parse]: "ב׳"
     * is as often Monday, and without the marks the letters are a word, so only an `integer` slot reads it.
     */
    fun gematria(word: String): Int? {
        val marks = word.count { it == HebrewLetters.GERESH || it == HebrewLetters.GERSHAYIM }
        if (marks != 1 || word.length < 2) return null
        var letters = word.filter { it != HebrewLetters.GERESH && it != HebrewLetters.GERSHAYIM }
        when (word.last()) {
            // A geresh follows one letter: "ג׳", or "לג׳" after a proclitic, which the lattice leaves whole.
            HebrewLetters.GERESH -> {
                if (letters.length == 2 && letters[0] in HebrewLetters.PROCLITIC_LETTERS) letters = letters.substring(1)
                if (letters.length != 1) return null
            }

            else -> if (letters.length < 2 || word[word.length - 2] != HebrewLetters.GERSHAYIM) return null
        }
        val values = letters.map { letterValues[it] ?: return null }
        // A number is written from the largest letter down ("כ״ג", "תשפ״ז"); "סופ״ש" is an abbreviation.
        if (values.zipWithNext().any { (a, b) -> b > a }) return null
        return values.sum()
    }

    /** Whether [word] is written in digits, "15" or "3.5". Not a regex: one request asks this thousands of times. */
    private fun isDigits(word: String): Boolean {
        val whole = word.indexOfFirst { it !in '0'..'9' }
        if (whole < 0) return word.isNotEmpty()
        return whole > 0 && word[whole] == '.' && whole + 1 < word.length &&
            (whole + 1 until word.length).all { word[it] in '0'..'9' }
    }

    /** Parses [text] when all of it is one number; null otherwise. */
    fun parse(text: String): Double? = parseWords(SlotWords.words(text))

    /** Parses a percentage: "15%", "15 אחוז", "עשרים אחוזים", or a bare number ("50"). Returns the number (15.0). */
    fun parsePercent(text: String): Double? = parsePercentWords(SlotWords.words(text))

    /** Like [parseWords], and also below zero: "מינוס ארבעים" is -40. */
    internal fun parseSignedWords(words: List<String>): Double? {
        val below = words.size > 1 && SlotWords.key(words[0]) == MINUS
        return if (below) parseWords(words.drop(1))?.let { -it } else parseWords(words)
    }

    internal fun parseWords(words: List<String>): Double? {
        if (words.isEmpty()) return null
        val m = parsePrefix(words, 0) ?: return null
        return if (m.end == words.size) m.value else null
    }

    internal fun parsePercentWords(words: List<String>): Double? {
        if (words.isEmpty()) return null
        if (words.size == 1) percentAliases[SlotWords.key(words[0])]?.let { return it }
        val m = parsePrefix(words, 0) ?: return null
        if (m.isFraction) return null
        var end = m.end
        while (end < words.size && SlotWords.key(words[end]) in percentWords) end++
        return if (end == words.size) m.value else null
    }

    /**
     * The longest number starting at [start]. [allowProclitic] lets the first word carry a proclitic ("בשמונה") or be one
     * ("ב", "10"); [andFirst] lets the first word start with the conjunction ו ("ועשרים").
     */
    internal fun parsePrefix(
        words: List<String>,
        start: Int,
        allowProclitic: Boolean = true,
        andFirst: Boolean = false,
    ): NumberMatch? {
        if (start >= words.size) return null
        if (allowProclitic && SlotWords.isBareProclitic(words[start]) && start + 1 < words.size) {
            parsePrefix(words, start + 1, allowProclitic = false, andFirst = andFirst)?.let { return it }
        }
        return Parser(words, start, allowProclitic).number(andFirst)
    }

    private class Parser(val words: List<String>, val start: Int, val allowProclitic: Boolean) {
        fun plain(i: Int): Atom? {
            if (i >= words.size) return null
            val w = words[i]
            if (isDigits(w)) return Atom(Kind.DIGITS, w.toDouble(), 1)
            val k = SlotWords.key(w)
            table[k]?.let { return it }
            if (i == start && allowProclitic) {
                for (stem in SlotWords.strippedReadings(w)) table[stem]?.let { return it }
            }
            return null
        }

        /** An atom introduced by the conjunction ו: "ועשרים", or "ו" + "30" from "ו-30". */
        fun anded(i: Int): Atom? {
            if (i >= words.size) return null
            val w = SlotWords.key(words[i])
            if (w == "ו") {
                val next = plain(i + 1) ?: return null
                return Atom(next.kind, next.value, next.len + 1, next.teenSuffix)
            }
            if (w.length > 1 && w[0] == 'ו') {
                val rest = w.substring(1)
                if (isDigits(rest)) return Atom(Kind.DIGITS, rest.toDouble(), 1)
                table[rest]?.let { return Atom(it.kind, it.value, 1, it.teenSuffix) }
            }
            return null
        }

        fun at(i: Int, and: Boolean): Atom? = if (and) anded(i) ?: plain(i) else plain(i)

        fun number(andFirst: Boolean): NumberMatch? {
            // Most words start no number, and each step below would ask again whether this one does.
            if (at(start, andFirst) == null) return null
            val whole = cardinal(start, andFirst)
            if (whole == null) {
                val f = at(start, andFirst) ?: return null
                if (f.kind != Kind.FRACTION) return null
                return NumberMatch(f.value, start + f.len, isFraction = true)
            }
            var (value, p) = whole
            var fraction = false
            val q = plain(p)
            when {
                q != null && q.kind == Kind.QUARTERS && value in 1.0..3.0 -> {
                    value *= 0.25
                    p += q.len
                    fraction = true
                }

                q != null && q.kind == Kind.POINT -> decimals(p + q.len)?.let { (d, end) ->
                    value += d
                    p = end
                }
            }
            val f = anded(p)
            if (f != null && f.kind == Kind.FRACTION) {
                value += f.value
                p += f.len
            }
            return NumberMatch(value, p, isFraction = fraction)
        }

        private fun decimals(from: Int): Pair<Double, Int>? {
            val digits = StringBuilder()
            var p = from
            while (true) {
                val a = plain(p) ?: break
                if (a.kind == Kind.UNIT && a.value < 10) {
                    digits.append(a.value.toInt())
                    p += a.len
                } else if (a.kind == Kind.DIGITS && digits.isEmpty()) {
                    digits.append(words[p].replace(".", ""))
                    p += a.len
                    break
                } else {
                    break
                }
            }
            if (digits.isEmpty()) {
                val s = small(from, false) ?: return null
                digits.append(s.first)
                p = s.second
            }
            return "0.$digits".toDouble() to p
        }

        private fun cardinal(from: Int, andFirst: Boolean): Pair<Double, Int>? {
            var p = from
            var total = 0.0
            var any = false
            // Millions.
            run {
                val s = smallOrDigits(p, andFirst)
                if (s != null) {
                    val m = plain(s.second)
                    if (m != null && (m.kind == Kind.MILLION || m.kind == Kind.MILLIONS)) {
                        total += s.first * m.value
                        p = s.second + m.len
                        any = true
                        return@run
                    }
                }
                val m = at(p, andFirst)
                if (m != null && m.kind == Kind.MILLION) {
                    total += m.value
                    p += m.len
                    any = true
                }
            }
            // Thousands.
            run {
                val and = any || andFirst
                val s = smallOrDigits(p, and)
                if (s != null) {
                    val t = plain(s.second)
                    if (t != null && t.kind == Kind.THOUSAND &&
                        (t.value == 1000.0 || SlotWords.key(words[s.second]) == thousandsPlural)
                    ) {
                        total += s.first * 1000.0
                        p = s.second + t.len
                        any = true
                        return@run
                    }
                }
                val t = at(p, and)
                if (t != null && t.kind == Kind.THOUSAND && SlotWords.key(stripAnd(words[p])) != thousandsPlural) {
                    total += t.value
                    p += t.len
                    any = true
                }
            }
            // The rest, below a thousand.
            val s = smallOrDigits(p, any || andFirst)
            if (s != null) {
                total += s.first
                p = s.second
                any = true
            }
            return if (any) total to p else null
        }

        private fun stripAnd(w: String): String = if (w.length > 1 && w[0] == 'ו') w.substring(1) else w

        private fun smallOrDigits(p: Int, and: Boolean): Pair<Double, Int>? {
            val a = at(p, and)
            if (a != null && a.kind == Kind.DIGITS) return a.value to p + a.len
            return small(p, and)?.let { it.first.toDouble() to it.second }
        }

        /** 0–999 in words: [hundreds] [ו] [tens [ו units] | unit עשר(ה) | unit]. */
        fun small(from: Int, andFirst: Boolean): Pair<Int, Int>? {
            var p = from
            var v = 0
            var any = false
            val first = at(p, andFirst)
            if (first != null && first.kind == Kind.HUNDRED) {
                v += first.value.toInt()
                p += first.len
                any = true
            } else if (first != null && first.kind == Kind.UNIT && first.value in 1.0..9.0) {
                val next = plain(p + first.len)
                if (next != null && next.kind == Kind.HUNDREDS) {
                    v += first.value.toInt() * 100
                    p += first.len + next.len
                    any = true
                }
            }
            val a = at(p, any || andFirst)
            if (a != null) {
                when (a.kind) {
                    Kind.UNIT -> {
                        val next = plain(p + a.len)
                        if (a.value in 1.0..9.0 && next != null && next.teenSuffix) {
                            v += 10 + a.value.toInt()
                            p += a.len + next.len
                        } else {
                            v += a.value.toInt()
                            p += a.len
                        }
                        any = true
                    }

                    Kind.TEN -> {
                        v += a.value.toInt()
                        p += a.len
                        any = true
                        val u = anded(p) ?: plain(p)?.takeIf { !it.teenSuffix }
                        if (u != null && u.kind == Kind.UNIT && u.value in 1.0..9.0) {
                            v += u.value.toInt()
                            p += u.len
                        }
                    }

                    else -> Unit
                }
            }
            return if (any) v to p else null
        }
    }
}
