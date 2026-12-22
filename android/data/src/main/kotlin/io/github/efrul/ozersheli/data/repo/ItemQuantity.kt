package io.github.efrul.ozersheli.data.repo

import io.github.efrul.ozersheli.data.model.ListItem
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The quantity of a list item, said at its start or its end (the design review, D39). [split] takes it out of the
 * text in a short written form, which the list shows at the side of the row:
 * - A count before the item: "×2" before a noun in the singular, which says how many of it ("2 חלב"), and the bare
 *   number before one in the plural, which is the count itself ("10 פיתות"). Up to 99, in digits or in words
 *   ("שלושה בקבוקי מים"), and not before a unit of time, money or distance ("10 דקות הליכה"). A number in words
 *   before a definite noun is a name ("שלושת המוסקטרים", "שני הצדדים"). A count of one is no quantity: "1 חלב" is
 *   "חלב".
 * - A count written with "×" at the end: "חלב ×2", "חלב x2".
 * - An amount of weight or volume, before the item or after it: "קילו עגבניות" → "1 ק״ג", "חצי קילו גבינה" →
 *   "0.5 ק״ג", "200 גרם גבינה צהובה" → "200 גרם", "קולה 1.5 ליטר" → "1.5 ליטר".
 *
 * Anything else stays in the text: "חלב 3%", "אייפון 15", "1. חלב", and a bare number at the end ("חלב 2"), which on
 * a list of tasks is as likely an hour as a count.
 */
object ItemQuantity {
    /** An item's [text] without its quantity, and the [quantity] in its written form, or null. */
    data class Split(val text: String, val quantity: String?)

    /** Splits [raw], an item as said or typed, into its text and its quantity. */
    fun split(raw: String): Split {
        val text = raw.trim()
        val words = text.split(SPACES).filter { it.isNotEmpty() }
        if (words.size < 2) return Split(text, null)
        return leadingMeasure(words) ?: leadingCount(words) ?: trailingMeasure(words) ?: trailingTimes(words)
            ?: Split(text, null)
    }

    /**
     * The item in one line, its quantity first, as it is said: "2 חלב", "10 פיתות", "קילו עגבניות", "חצי קילו גבינה",
     * "200 גרם גבינה צהובה". For a spoken answer, a shared list and a widget.
     */
    fun inline(text: String, quantity: String?): String {
        val q = quantity?.trim().orEmpty()
        if (q.isEmpty()) return text
        if (q.startsWith(TIMES)) return "${q.substring(1)} $text"
        val parts = q.split(' ')
        val amount = parts[0].toBigDecimalOrNull()
        val unit = parts.getOrNull(1)
        val word = SPOKEN_UNITS[unit]
        if (amount == null || parts.size != 2 || word == null || unit !in WHOLE_UNITS) return "$q $text"
        val said = when (amount.stripTrailingZeros()) {
            BigDecimal.ONE -> word
            HALF -> "חצי $word"
            ONE_AND_HALF -> "$word וחצי"
            else -> "${format(amount)} $word"
        }
        return "$said $text"
    }

    /** [item] in one line, its quantity first ([inline]). */
    fun inline(item: ListItem): String = inline(item.text, item.quantity)

    /**
     * A quantity that was typed for [text], in its written form: "2" is "×2" of "חלב" and "2" of "פיתות", "חצי קילו" is
     * "0.5 ק״ג", and other words stay as they are ("חבילה גדולה"). One of it, or nothing, is null.
     */
    fun typed(text: String, said: String): String? {
        val raw = said.trim().replace(SIGN_FIRST, "$1")
        if (raw.isEmpty() || raw == "1") return null
        val read = split("$raw $text")
        return if (read.quantity != null && read.text == text.trim()) read.quantity else raw
    }

    /**
     * [quantity] of [text] with one step more of it, or with one less when not [up]: none, "×2", "×3"; "10", "11"; "1 ק״ג",
     * "1.5 ק״ג"; "200 גרם", "250 גרם". Less than the least is null, which is one of it. Words with no number in them stay.
     */
    fun step(text: String, quantity: String?, up: Boolean): String? {
        if (quantity.isNullOrBlank()) return if (up) typed(text, "2") else null
        val amount = Amount.of(quantity) ?: return quantity
        val by = when (amount.unit) {
            in WHOLE_UNITS -> HALF
            in SMALL_UNITS -> SMALL_STEP
            else -> BigDecimal.ONE
        }
        val next = if (up) amount.number + by else amount.number - by
        val none = next < by || (amount.unit !in MEASURES && next <= BigDecimal.ONE)
        return if (none) null else amount.copy(number = next).toString()
    }

    /** [quantity] without the sign of how many: "2" for "×2"; the rest as it is written. */
    fun plain(quantity: String?): String = quantity.orEmpty().removePrefix(TIMES)

    /** The unit that [quantity] is in ([UNITS_OFFERED]), or null when it counts pieces. */
    fun unit(quantity: String?): String? = quantity?.let { Amount.of(it) }?.unit

    /**
     * [quantity] of [text] in [unit], or in pieces for null. A number that makes no sense in it changes: "×2" in grams is
     * 100, and "200 גרם" in kilos is one.
     */
    fun inUnit(text: String, quantity: String?, unit: String?): String? {
        val amount = quantity?.let { Amount.of(it) }
        val small = amount?.unit in SMALL_UNITS
        val number = when {
            unit in SMALL_UNITS -> amount?.number?.takeIf { small } ?: HUNDRED
            amount == null || small -> BigDecimal.ONE
            unit == null -> amount.number.setScale(0, RoundingMode.UP)
            else -> amount.number
        }
        return if (unit == null) typed(text, format(number)) else Amount("", number, unit).toString()
    }

    /** A quantity taken apart: "×2", "10", "1.5 ק״ג", "2 חבילות". */
    private data class Amount(val sign: String, val number: BigDecimal, val unit: String?) {
        override fun toString(): String = sign + format(number) + unit?.let { " $it" }.orEmpty()

        companion object {
            private val FORM = Regex("^(×?)(\\d{1,4}(?:[.,]\\d{1,2})?)(?:\\s+(.+))?$")

            fun of(quantity: String): Amount? {
                val (sign, number, unit) = FORM.find(quantity.trim())?.destructured ?: return null
                return Amount(sign, number.replace(',', '.').toBigDecimal(), unit.ifEmpty { null })
            }
        }
    }

    /** The units that a quantity is given in by hand, besides pieces. */
    val UNITS_OFFERED = listOf("ק״ג", "גרם", "ליטר")

    /** "קילו עגבניות", "2 קילו עגבניות", "קילו וחצי עגבניות", "200 גרם של גבינה". */
    private fun leadingMeasure(words: List<String>): Split? {
        var i = 0
        val amount: BigDecimal
        val unit: String
        val bare = unitOf(words[0])?.takeIf { it in WHOLE_UNITS }
        if (bare != null) {
            unit = bare
            i = 1
            amount = if (words.getOrNull(1) == AND_HALF) {
                i = 2
                ONE_AND_HALF
            } else {
                BigDecimal.ONE
            }
        } else {
            val (number, used) = amountAt(words, 0) ?: return null
            i = used
            unit = words.getOrNull(i)?.let(::unitOf) ?: return null
            i++
            amount = number
        }
        if (words.getOrNull(i) == OF) i++
        if (i >= words.size) return null
        return Split(words.drop(i).joinToString(" "), "${format(amount)} $unit")
    }

    /** "2 חלב", "10 פיתות", "שלושה בקבוקי מים". */
    private fun leadingCount(words: List<String>): Split? {
        val (count, used) = countAt(words, 0) ?: return null
        val next = clean(words[used])
        if (next in NOT_ITEMS || next.toBigDecimalOrNull() != null || countAt(words, used) != null) return null
        // "2 קילו" with nothing after it is an amount of nothing, not two of "קילו".
        if (unitOf(next) != null) return null
        if (!DIGITS.matches(words[0]) && next.length > 2 && next.startsWith("ה")) return null
        val rest = words.drop(used)
        val text = rest.joinToString(" ")
        if (count == 1) return Split(text, null)
        val plural = rest.any { w -> clean(w).let { it.length >= 3 && (it.endsWith("ים") || it.endsWith("ות")) } }
        return Split(text, if (plural) "$count" else "$TIMES$count")
    }

    /** "עגבניות 2 קילו", "עגבניות קילו", "עגבניות קילו וחצי", "גבינה 200 גרם". */
    private fun trailingMeasure(words: List<String>): Split? {
        var end = words.size
        var half = false
        if (words[end - 1] == AND_HALF) {
            half = true
            end--
        }
        if (end < 2) return null
        val unit = unitOf(words[end - 1]) ?: return null
        end--
        var amount = BigDecimal.ONE
        val before = amountBefore(words, end)
        if (before != null) {
            amount = before.first
            end = before.second
        } else if (unit !in WHOLE_UNITS) {
            return null
        }
        if (half) {
            if (amount.stripTrailingZeros().scale() > 0) return null
            amount += HALF
        }
        if (end < 1) return null
        return Split(words.take(end).joinToString(" "), "${format(amount)} $unit")
    }

    /** "חלב ×2", "חלב x2", "חלב 2x", "חלב × 2". */
    private fun trailingTimes(words: List<String>): Split? {
        val last = words.last()
        val glued = Regex("^[×xX*](\\d{1,2})$").find(last) ?: Regex("^(\\d{1,2})[×xX*]$").find(last)
        val (count, end) = when {
            glued != null -> glued.groupValues[1].toInt() to words.size - 1

            words.size >= 3 && words[words.size - 2] in TIMES_SIGNS && last.matches(Regex("\\d{1,2}")) ->
                last.toInt() to words.size - 2

            else -> return null
        }
        if (count < 1 || end < 1) return null
        val text = words.take(end).joinToString(" ")
        return Split(text, if (count == 1) null else "$TIMES$count")
    }

    /** An amount at [i]: digits ("1.5", "200"), a number word, or "חצי", with "וחצי" after it; and where it ends. */
    private fun amountAt(words: List<String>, i: Int): Pair<BigDecimal, Int>? {
        val word = words.getOrNull(i) ?: return null
        var (amount, end) = when {
            word == HALF_WORD -> HALF to i + 1
            DIGITS.matches(word) -> (word.replace(',', '.').toBigDecimalOrNull() ?: return null) to i + 1
            else -> numberWordAt(words, i)?.let { (n, e) -> BigDecimal(n) to e } ?: return null
        }
        if (amount.signum() <= 0) return null
        if (words.getOrNull(end) == AND_HALF && amount != HALF) {
            amount += HALF
            end++
        }
        return amount to end
    }

    /** The amount that ends right before [end] ("200", "2 וחצי", "שני", "חצי"), and where it starts. */
    private fun amountBefore(words: List<String>, end: Int): Pair<BigDecimal, Int>? {
        for (start in (end - 1) downTo maxOf(0, end - 3)) {
            val (amount, stop) = amountAt(words, start) ?: continue
            if (stop == end) return amount to start
        }
        return null
    }

    /** A count at [i]: a whole number from 1 to 99, in digits or in words; and where it ends. */
    private fun countAt(words: List<String>, i: Int): Pair<Int, Int>? {
        val word = words.getOrNull(i) ?: return null
        if (Regex("\\d{1,2}").matches(word)) return word.toInt().takeIf { it >= 1 }?.let { it to i + 1 }
        return numberWordAt(words, i)
    }

    /** A number in Hebrew words at [i]: "שניים", "שלושת", "תריסר", "עשרים", "שתים עשרה"; and where it ends. */
    private fun numberWordAt(words: List<String>, i: Int): Pair<Int, Int>? {
        val word = clean(words.getOrNull(i) ?: return null)
        val unit = UNITS[word]
        if (unit != null) {
            val teen = words.getOrNull(i + 1)?.let(::clean)
            if (teen != null && teen in TEENS && unit < 10) return unit + 10 to i + 2
            return unit to i + 1
        }
        return (OTHER_NUMBERS[word] ?: return null) to i + 1
    }

    private fun unitOf(word: String): String? = WEIGHTS_AND_VOLUMES[clean(word)]

    /** [word] without quotes and punctuation around it: "ק\"ג" → "קג", "ש״ח" → "שח". */
    private fun clean(word: String): String = word.replace(QUOTES, "").trim('.', ',', ':', ';', '!', '?', '(', ')')

    /** "1", "0.5", "1.5", "200": no trailing zeros, a point for decimals. */
    private fun format(amount: BigDecimal): String = amount.stripTrailingZeros().toPlainString()

    private val SPACES = Regex("\\s+")
    private val QUOTES = Regex("[\"'׳״`]")
    private val DIGITS = Regex("\\d{1,4}([.,]\\d{1,2})?")
    private val HALF = BigDecimal("0.5")
    private val ONE_AND_HALF = BigDecimal("1.5")
    private val SMALL_STEP = BigDecimal(50)
    private val HUNDRED = BigDecimal(100)
    private val SIGN_FIRST = Regex("^[×xX*]\\s*(\\d{1,2})$")
    private const val TIMES = "×"
    private val TIMES_SIGNS = setOf("×", "x", "X", "*")
    private const val HALF_WORD = "חצי"
    private const val AND_HALF = "וחצי"
    private const val OF = "של"

    /** The units of weight and volume, by their keys ([clean]), with their written form. */
    private val WEIGHTS_AND_VOLUMES = mapOf(
        "קג" to "ק״ג",
        "קילו" to "ק״ג",
        "קילוגרם" to "ק״ג",
        "קילוגרמים" to "ק״ג",
        "גרם" to "גרם",
        "גרמים" to "גרם",
        "ליטר" to "ליטר",
        "ליטרים" to "ליטר",
        "מל" to "מ״ל",
        "מיליליטר" to "מ״ל",
    )

    /** How a written unit is said, and which units are said without "1" and with "חצי" ("קילו", "חצי ליטר"). */
    private val SPOKEN_UNITS = mapOf("ק״ג" to "קילו", "ליטר" to "ליטר", "גרם" to "גרם", "מ״ל" to "מ״ל")
    private val WHOLE_UNITS = setOf("ק״ג", "ליטר")
    private val SMALL_UNITS = setOf("גרם", "מ״ל")
    private val MEASURES = WHOLE_UNITS + SMALL_UNITS

    /** The numbers one to ten in words, without the construct forms ("שלושת"), which come before a definite noun. */
    private val UNITS = mapOf(
        "אחד" to 1, "אחת" to 1,
        "שניים" to 2, "שנים" to 2, "שתיים" to 2, "שתים" to 2, "שני" to 2, "שתי" to 2,
        "שלושה" to 3, "שלוש" to 3, "ארבעה" to 4, "ארבע" to 4, "חמישה" to 5, "חמש" to 5,
        "שישה" to 6, "שש" to 6, "שבעה" to 7, "שבע" to 7, "שמונה" to 8, "תשעה" to 9, "תשע" to 9,
        "עשרה" to 10, "עשר" to 10,
    )
    private val TEENS = setOf("עשר", "עשרה")
    private val OTHER_NUMBERS = mapOf(
        "תריסר" to 12, "עשרים" to 20, "שלושים" to 30, "ארבעים" to 40, "חמישים" to 50,
        "שישים" to 60, "שבעים" to 70, "שמונים" to 80, "תשעים" to 90,
    )

    /**
     * Words after a number that make it something other than a count of items: time ("10 דקות", "8 בבוקר", "8
     * וחצי"), money, percent, distance and how often ("3 פעמים").
     */
    private val NOT_ITEMS = setOf(
        "שנייה", "שניות", "דקה", "דקות", "שעה", "שעות", "יום", "ימים",
        "שבוע", "שבועות", "חודש", "חודשים", "שנה", "שנים",
        "בבוקר", "בערב", "בלילה", "בצהריים", "בצהרים", "אחהצ", "וחצי", "ורבע", "ועשרה", "ועשרים", "פחות",
        "שקל", "שקלים", "שח", "₪", "אגורות", "דולר", "דולרים", "יורו", "אחוז", "אחוזים", "%",
        "מטר", "מטרים", "קמ", "קילומטר", "קילומטרים", "סמ", "סנטימטר", "ממ",
        "פעם", "פעמים",
    )
}
