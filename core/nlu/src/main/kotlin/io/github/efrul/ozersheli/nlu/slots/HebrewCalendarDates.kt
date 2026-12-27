package io.github.efrul.ozersheli.nlu.slots

import com.kosherjava.zmanim.hebrewcalendar.JewishDate
import io.github.efrul.ozersheli.nlu.SaidCalendar
import java.time.LocalDate

/**
 * Dates of the Hebrew calendar, read by the `date` slot (docs/nlu/stage1-rules.md §4, U24).
 *
 * Examples: "כ״ו בטבת", "כו טבת", "בכ״ו בטבת", "ט״ו בשבט", "ה׳ באדר ב׳", "20 בכסלו", "עשרים ושישה בטבת",
 * "הראשון בניסן", "כ״ו בטבת תשפ״ז", "ז׳ באדר ה׳תשפ״ז", "י״ב בחודש ניסן", "כף טבת", "יוד גימל בשבט".
 *
 * The day can be written in letters with gershayim or a geresh, or without them, the way speech recognition writes
 * it ("כו", "טו"): without marks it counts only when a Hebrew month follows. A date without a year is the next time it
 * comes (today counts). "אדר" is Adar in a common year and Adar II in a leap year; "אדר א׳" and "אדר ב׳" are Adar in a
 * common year. A day that a month lacks that year (ל׳ בכסלו, ל׳ באדר א׳) moves to the next year that has it.
 */
internal object HebrewCalendarDates {
    /** A Hebrew month as said; [ADAR_I] and [ADAR_II] fall back to Adar in a common year. */
    enum class Month(val jewish: Int) {
        TISHREI(JewishDate.TISHREI),
        CHESHVAN(JewishDate.CHESHVAN),
        KISLEV(JewishDate.KISLEV),
        TEVET(JewishDate.TEVES),
        SHVAT(JewishDate.SHEVAT),
        ADAR(JewishDate.ADAR),
        ADAR_I(JewishDate.ADAR),
        ADAR_II(JewishDate.ADAR_II),
        NISAN(JewishDate.NISSAN),
        IYAR(JewishDate.IYAR),
        SIVAN(JewishDate.SIVAN),
        TAMUZ(JewishDate.TAMMUZ),
        AV(JewishDate.AV),
        ELUL(JewishDate.ELUL),
    }

    private val months: Map<String, Month> = mapOf(
        "תשרי" to Month.TISHREI,
        "חשון" to Month.CHESHVAN, "חשוון" to Month.CHESHVAN, "מרחשון" to Month.CHESHVAN, "מרחשוון" to Month.CHESHVAN,
        "כסלו" to Month.KISLEV, "כסליו" to Month.KISLEV,
        "טבת" to Month.TEVET,
        "שבט" to Month.SHVAT,
        "אדר" to Month.ADAR,
        "ניסן" to Month.NISAN,
        "אייר" to Month.IYAR, "איר" to Month.IYAR,
        "סיון" to Month.SIVAN, "סיוון" to Month.SIVAN,
        "תמוז" to Month.TAMUZ,
        "אב" to Month.AV,
        "אלול" to Month.ELUL,
    ).mapKeys { SlotWords.key(it.key) }

    /** What follows "אדר" to say which one. */
    private val adarFirst = SlotWords.keys("א", "א׳", "ראשון")
    private val adarSecond = SlotWords.keys("ב", "ב׳", "שני")

    /** "מר חשוון" in two words, "מנחם אב". */
    private val monthPrefixes = SlotWords.keys("מר", "מנחם")
    private val monthWord = SlotWords.keys("חודש", "בחודש", "לחודש")
    private val yearWord = SlotWords.keys("שנת", "בשנת", "לשנת", "שנה")

    /** Words that look like a proclitic and a letter: "לא בטבת" is "not in Tevet". */
    private val commonWords = SlotWords.keys("לא", "בא", "לי", "לו", "בו", "מי")

    private val letterValues: Map<Char, Int> = buildMap {
        "אבגדהוזחט".forEachIndexed { i, c -> put(c, i + 1) }
        "יכלמנסעפצ".forEachIndexed { i, c -> put(c, (i + 1) * 10) }
        "קרשת".forEachIndexed { i, c -> put(c, (i + 1) * 100) }
    }

    /** The letters of a day by their names, as speech recognition writes them: "כף טבת" is כ׳ בטבת. */
    private val letterNames: Map<String, Char> = mapOf(
        'א' to "אלף", 'ב' to "בית", 'ג' to "גימל", 'ד' to "דלת", 'ה' to "הא", 'ו' to "וו|ואו", 'ז' to "זין",
        'ח' to "חית", 'ט' to "טית|טת", 'י' to "יוד", 'כ' to "כף", 'ל' to "למד",
    ).flatMap { (letter, names) -> names.split('|').map { SlotWords.key(it) to letter } }.toMap()

    /** Keys of the month words (for the lattice's "known stem" check). */
    val vocabulary: Set<String> = months.keys + monthPrefixes + monthWord + yearWord

    /** Whether all of [text] is a Hebrew date ("י״ז בתמוז", "בי״ז בתמוז"). */
    fun isHebrewDate(text: String): Boolean {
        val words = SlotWords.words(text)
        var p = 0
        while (p < words.size - 1 && SlotWords.isBareProclitic(words[p])) p++
        return words.isNotEmpty() && parse(words, p, ANY_DAY) != null
    }

    /** The Hebrew month that [word] names, with or without a leading ב or ל ("בטבת"). */
    fun monthOf(word: String): Month? {
        val k = SlotWords.key(word)
        months[k]?.let { return it }
        if (k.length > 2 && (k[0] == 'ב' || k[0] == 'ל')) months[k.substring(1)]?.let { return it }
        return null
    }

    /**
     * Reads a Hebrew date that starts at [p] and runs to the end of [said]: a day, a month and an optional year.
     * Null when the words are not all one.
     */
    fun parse(said: List<String>, p: Int, today: LocalDate): DateMatch? {
        if (p >= said.size) return null
        val words = said.subList(0, p) + apart(said[p]) + said.subList(p + 1, said.size)
        val n = words.size
        for ((day, afterDay) in days(words, p)) {
            val (month, afterMonth) = month(words, afterDay) ?: continue
            if (afterMonth == n) return next(day, month, today)?.let { DateMatch(it, said = SaidCalendar.HEBREW) }
            val year = year(words, afterMonth) ?: continue
            return of(day, month, year)?.let { DateMatch(it, said = SaidCalendar.HEBREW) }
        }
        return null
    }

    /** The day and the month of one [word] that a geresh holds together: "כו׳טבת". */
    private fun apart(word: String): List<String> {
        val at = word.indexOfFirst { it == '׳' || it == '\'' }
        if (at < 1 || monthOf(word.substring(at + 1)) == null) return listOf(word)
        return listOf(word.substring(0, at + 1), word.substring(at + 1))
    }

    /** Every reading of a day of the month at [p], with the index after it. */
    private fun days(words: List<String>, p: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(3)
        val w = words[p]
        // The letters said one at a time, as speech recognition writes them: "י ב" is י״ב, "כ ה" is כ״ה.
        if (p + 1 < words.size && w.length == 1 && w[0] in "יכ") {
            val unit = words[p + 1].singleOrNull()?.let { letterValues[it] }
            if (unit != null && unit < 10) out += (letterValues.getValue(w[0]) + unit) to p + 2
        }
        named(words, p)?.let { out += it }
        letters(w)?.let { out += it to p + 1 }
        // A proclitic on the letters: "בכ״ו", "לטו", "עד כו" is two words and needs none.
        if (w.length >= 2 && w[0] in "בלמו" && (w.any { it in MARKS } || SlotWords.key(w) !in commonWords)) {
            letters(w.substring(1))?.let { out += it to p + 1 }
        }
        // "בא אייר" is ב-א׳ באייר, as speech recognition writes it. "בא באייר" is one who came.
        if (w == "בא" && words.getOrNull(p + 1)?.let { SlotWords.key(it) } in months) out += 1 to p + 1
        w.toIntOrNull()?.let { out += it to p + 1 }
        HebrewNumbers.ordinal(w)?.let { out += it to p + 1 }
        HebrewNumbers.parsePrefix(words, p, allowProclitic = true)?.let { m ->
            if (!m.isFraction && m.value == Math.floor(m.value)) out += m.value.toInt() to m.end
        }
        return out.filter { it.first in 1..30 }.distinct()
    }

    /** A day at [p] whose letters are said by their names, one or two of them: "כף", "בכף", "יוד גימל". */
    private fun named(words: List<String>, p: Int): Pair<Int, Int>? {
        val k = SlotWords.key(words[p])
        val letter = letterNames[k] ?: k.takeIf { it.length > 2 && it[0] in "בל" }?.let { letterNames[it.substring(1)] }
        val first = letterValues[letter ?: return null] ?: return null
        val unit = words.getOrNull(p + 1)?.let { letterNames[SlotWords.key(it)] }?.let { letterValues[it] }
        return if (letter in "יכ" && unit != null && unit < 10) first + unit to p + 2 else first to p + 1
    }

    /**
     * A number written in Hebrew letters, with gershayim, a geresh or neither: "כ״ו", "ה׳", "כו", "טו", "ג". A geresh
     * follows one letter and gershayim come before the last one, so "בא׳" is no number (it is ב and א׳).
     */
    private fun letters(word: String): Int? {
        val marks = word.count { it in MARKS }
        if (marks > 1) return null
        val letters = word.filter { it !in MARKS }
        if (letters.isEmpty() || letters.length > 2) return null
        if (marks == 1) {
            val at = word.indexOfFirst { it in MARKS }
            val geresh = word[at] == '׳' || word[at] == '\''
            // A geresh after two letters is a common way to type gershayim ("יב'"); the two letters are then checked
            // as tens and units below, so "בא׳" is still ב and א׳.
            if (geresh && at != word.length - 1) return null
            if (!geresh && (at != word.length - 2 || letters.length != 2)) return null
        }
        // Without a geresh, ב, ה, ו, ל, מ and ש alone are a proclitic or an article ("ב טבת"), and not a day.
        if (letters.length == 1 && marks == 0 && letters[0] in "בהולמש") return null
        val values = letters.map { letterValues[it] ?: return null }
        // Two letters are tens and units (י״א…י״ט, כ״א…כ״ט), and 15 and 16 are ט״ו and ט״ז: "זה" and "כי" are words.
        if (letters.length == 2) {
            val tensAndUnits = letters[0] in "יכ" && values[1] < 10
            if (!tensAndUnits && letters != "טו" && letters != "טז") return null
        }
        if (letters == "יה" || letters == "יו") return null
        return values.sum()
    }

    /** The month at [p] ("טבת", "בטבת", "ב טבת", "בחודש טבת", "אדר ב׳"), with the index after it. */
    private fun month(words: List<String>, p: Int): Pair<Month, Int>? {
        val n = words.size
        var q = p
        if (q >= n) return null
        val k0 = SlotWords.key(words[q])
        if ((k0 == "ב" || k0 == "ל") && q + 1 < n) q++
        if (SlotWords.key(words[q]) in monthWord && q + 1 < n) q++
        // "מר חשוון", "מנחם אב", also "במר חשוון".
        val pk = SlotWords.key(words[q]).let {
            if (it.length > 2 &&
                (it[0] == 'ב' || it[0] == 'ל')
            ) {
                it.substring(1)
            } else {
                it
            }
        }
        if (pk in monthPrefixes && q + 1 < n && months.containsKey(SlotWords.key(words[q + 1]))) q++
        var month = monthOf(words[q]) ?: return null
        q++
        if (month == Month.ADAR && q < n) {
            val k = SlotWords.key(words[q])
            when (k) {
                in adarFirst -> month = Month.ADAR_I
                in adarSecond -> month = Month.ADAR_II
            }
            if (month != Month.ADAR) q++
        }
        return month to q
    }

    /** A year at [p] that runs to the end: "תשפ״ז", "ה׳תשפ״ז", "ה׳ תשפ״ז", "בשנת תשפ״ז", "5787". */
    private fun year(words: List<String>, p: Int): Int? {
        val n = words.size
        var q = p
        if (q < n && SlotWords.key(words[q]) in yearWord) q++
        if (q >= n) return null
        words[q].toIntOrNull()?.let { return if (q + 1 == n && it in 5000..6000) it else null }
        var thousands = 0
        // "ה׳" before the year, as its own word or joined to it.
        var w = words[q]
        if (SlotWords.key(w) == "ה" && q + 1 < n) {
            thousands = 5000
            w = words[++q]
        } else if (w.length > 3 && w[0] == 'ה' && w[1] == '׳') {
            thousands = 5000
            w = w.substring(2)
        }
        if (q + 1 != n) return null
        val letters = w.filter { it != '״' && it != '׳' && it != '"' && it != '\'' }
        if (letters.length < 2) return null
        val values = letters.map { letterValues[it] ?: return null }
        // Hundreds from the largest down (ת before ש: תשפ״ז), then tens and units.
        if (values.zipWithNext().any { (a, b) -> b > a && !(a == 400 && b == 400) }) return null
        val sum = values.sum()
        if (sum !in 1..999) return null
        if (thousands == 0) thousands = 5000
        return thousands + sum
    }

    /** The next [day] of [month] on or after [today]. */
    private fun next(day: Int, month: Month, today: LocalDate): LocalDate? {
        val start = JewishDate(today).jewishYear
        for (year in start..start + MAX_YEARS) {
            val date = of(day, month, year) ?: continue
            if (!date.isBefore(today)) return date
        }
        return null
    }

    /** [day] of [month] in Hebrew [year], or null when that month has no such day that year. */
    fun of(day: Int, month: Month, year: Int): LocalDate? {
        val leap = JewishDate.isJewishLeapYear(year)
        val jewishMonth = when (month) {
            Month.ADAR -> if (leap) JewishDate.ADAR_II else JewishDate.ADAR
            Month.ADAR_I -> JewishDate.ADAR
            Month.ADAR_II -> if (leap) JewishDate.ADAR_II else JewishDate.ADAR
            else -> month.jewish
        }
        if (day !in 1..30) return null
        return runCatching {
            val first = JewishDate(year, jewishMonth, 1)
            if (day > first.daysInJewishMonth) return null
            JewishDate(year, jewishMonth, day).localDate
        }.getOrNull()
    }

    /** Any day: only whether the words are a date matters. */
    private val ANY_DAY: LocalDate = LocalDate.of(2026, 1, 1)

    private const val MARKS = "״׳\"'"

    /** Years to look ahead for a day that some years lack (ל׳ בחשוון can skip two years). */
    private const val MAX_YEARS = 4
}
