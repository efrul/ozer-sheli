package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewWeekdays
import io.github.efrul.ozersheli.nlu.slots.SlotWords
import io.github.efrul.ozersheli.nlu.slots.WhenWords
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import java.time.DayOfWeek

/**
 * The words of a request with a trigger that say when it holds, and not what happens: "בלילה" of "כשאני מגיע הביתה
 * בלילה תדליק את הפנס", "בסופי שבוע" of "כשאמא מתקשרת רק בסופי שבוע…" (docs/nlu/stage1-rules.md §5). Here is only where
 * they stand and how a condition would say them; whether they are a value of the trigger or of a step,
 * [CompoundRecognizer] finds out.
 *
 * It takes only words that are clearly of time: a part of the day with "ב" ("בלילה", and not the "לילה" of "לילה טוב"),
 * days, hours, and the sun ("אחרי השקיעה").
 */
internal object HeldWhen {
    /**
     * The words from [from] until [to], with the "רק" before them from [start]. [readable] is false when a condition
     * cannot say them, whatever they are: "חוץ משבת", "עד הערב", "בבוקר או בערב".
     */
    class Span(val start: Int, val from: Int, val to: Int, val readable: Boolean) {
        /** "רק" is said before them. */
        val only: Boolean get() = start < from
    }

    /**
     * Where the [words] of a request say when, in order; null is a punctuation mark. None at all when one of them is
     * said in the negative ("אבל לא בשבת"): without the "לא" they would say the opposite. [endsBefore] tells whether
     * what is said ends before a word: "בשני" is a day in "בשני תדליק", and not in "בשני הטלפונים".
     */
    fun spans(words: List<String?>, endsBefore: (Int) -> Boolean): List<Span> {
        val spans = ArrayList<Span>()
        var i = 0
        while (i < words.size) {
            var to = endAt(words, i, endsBefore)
            if (to == null) {
                i++
                continue
            }
            var joined = false
            while (true) {
                to = endOfNext(words, to!!, endsBefore) ?: break
                joined = true
            }
            val before = key(words, i - 1)
            if (before in NOT) return emptyList()
            spans += when (before) {
                in EXCEPT, UNTIL -> Span(i - 1, i - 1, to!!, readable = false)
                in ONLY -> Span(if (key(words, i - 2) in BUT) i - 2 else i - 1, i, to!!, !joined)
                else -> Span(i, i, to!!, !joined)
            }
            i = to
        }
        return spans
    }

    /**
     * How a condition may say [words], one list of phrases for each way to part them: "ביום שישי בערב" is one thing, or
     * "ביום שישי" and "בערב". Each phrase comes as it is said and without the letter or the word that leads into it:
     * "ביום שישי", "יום שישי". None for a day that comes once: "מחר", "הערב".
     */
    fun conditions(words: List<String>): List<List<List<String>>> = buildList {
        phrases(words)?.let { add(listOf(it)) }
        for (k in 1 until words.size) {
            val first = words.subList(0, k)
            val second = words.subList(k, words.size)
            if (isWhen(first, null) && isWhen(second, null)) {
                add(listOf(phrases(first) ?: continue, phrases(second) ?: continue))
            }
        }
    }

    private fun phrases(words: List<String>): List<String>? {
        val first = SlotWords.key(words[0])
        if (first in ONCE || (first.startsWith("ל") && first !in AROUND)) return null
        val said = words.joinToString(" ")
        val rest = words.drop(1)
        return when {
            // "משמונה עד עשר" is "בין שמונה עד עשר", and "מראשון עד חמישי" is "ראשון עד חמישי".
            first == "מ" -> listOf("$BETWEEN ${rest.joinToString(" ")}")

            first.startsWith("מ") -> said.drop(1).let { listOf("$BETWEEN $it", it) }

            first in LEADING && rest.isNotEmpty() -> listOf(said, rest.joinToString(" "))

            first.startsWith("ב") && first.length > 2 -> listOf(said, said.drop(1))

            else -> listOf(said)
        }
    }

    /** Where the words from [i] that say when end; null when none do. */
    private fun endAt(words: List<String?>, i: Int, endsBefore: (Int) -> Boolean): Int? {
        val run = words.drop(i).takeWhile { it != null }.filterNotNull()
        if (run.isEmpty() || !mayStart(run)) return null
        val length = (minOf(run.size, WhenWords.MAX_WORDS) downTo 1).firstOrNull {
            isWhen(run.subList(0, it), words.getOrNull(i - 1))
        } ?: return null
        // "בשני הטלפונים", "בראשון שמגיע": a number in order, and no day.
        if (length == 1 && SlotWords.key(run[0]) in ORDINALS && !endsBefore(i + 1)) return null
        return i + length
    }

    /** Where one more time after "או" or "ו" ends: "בבוקר | או בערב", "בבוקר | ובערב". */
    private fun endOfNext(words: List<String?>, i: Int, endsBefore: (Int) -> Boolean): Int? {
        val next = words.getOrNull(i) ?: return null
        val key = SlotWords.key(next)
        if (key == OR) return endAt(words, i + 1, endsBefore)
        if (!key.startsWith("ו") || key.length < 3) return null
        return endAt(words.take(i) + next.drop(1) + words.drop(i + 1), i, endsBefore)
    }

    /** A quick look at the first word: "בלילה", "משמונה", "מחר", "אחרי", "כל", or a length before "לפני השקיעה". */
    private fun mayStart(words: List<String>): Boolean {
        val key = SlotWords.key(words[0])
        if (key in NOW || key in WAITS) return false
        return key[0] == 'ב' || key[0] == 'מ' || key in ONCE || key in AROUND || key in EVERY || key == UNTIL ||
            key == DAY || ZmanTimes.phrases(words.take(WhenWords.MAX_WORDS)).any { it.first == 0 }
    }

    private fun isWhen(words: List<String>, before: String?): Boolean {
        val first = SlotWords.key(words[0])
        val rest = words.drop(1)
        return when {
            first in LEADING && rest.isNotEmpty() && WhenWords.isPartOfDay(rest) -> true
            first in LEADING && rest.size == 1 && SlotWords.key(rest[0]) in WEEK -> true
            else -> WhenWords.say(words, before) || isDays(words) || isByZman(words) || isFromTo(words)
        }
    }

    /** "מ-8 עד 10", "מיום ראשון עד יום חמישי". */
    private fun isFromTo(words: List<String>): Boolean {
        if (!SlotWords.key(words[0]).startsWith("מ")) return false
        val said = if (words[0].length == 1) words.drop(1) else listOf(words[0].drop(1)) + words.drop(1)
        val until = said.indexOfFirst { SlotWords.key(it) == UNTIL }
        if (until < 1 || until == said.size - 1) return false
        return isDays(said) || listOf(said.subList(0, until), said.subList(until + 1, said.size)).all { hour ->
            HebrewTimes.parseClock(hour, 0, hour.size) != null
        }
    }

    /** "בימי ראשון עד חמישי", "בסופי שבוע", "ביום שישי", and not "כל יום", which is always. */
    private fun isDays(words: List<String>): Boolean {
        val last = SlotWords.key(words.last())
        if (last in LEADS_ON || SlotWords.isBareProclitic(words.last())) return false
        val days = HebrewWeekdays.parseWords(words, oneDay = true) ?: return false
        return days.size < DayOfWeek.entries.size
    }

    /** "אחרי השקיעה", "עשרים דקות לפני הזריחה", "במוצאי שבת": all of [words], and not only the name of the zman. */
    private fun isByZman(words: List<String>): Boolean =
        ZmanTimes.phrases(words).any { it.first == 0 && it.last == words.size - 1 } &&
            (SlotWords.key(words[0]).startsWith("ב") || words.any { SlotWords.key(it) in AROUND })

    /** Whether [words] name a zman somewhere: "נכנסת שבת", "השמש שוקעת". */
    fun namesZman(words: List<String>): Boolean = ZmanTimes.phrases(words).isNotEmpty()

    private fun key(words: List<String?>, i: Int): String? = words.getOrNull(i)?.let(SlotWords::key)

    private const val BETWEEN = "בין"
    private val OR = SlotWords.key("או")
    private val UNTIL = SlotWords.key("עד")
    private val DAY = SlotWords.key("יום")
    private val EVERY = SlotWords.keys("כל", "בכל")
    private val AROUND = HebrewTimes.BEFORE + HebrewTimes.AFTER + SlotWords.key("לפנות")

    /** What comes once: a day of the calendar, and the part of this day. */
    private val ONCE = SlotWords.keys(
        "היום", "מחר", "מחרתיים", "מחרתים", "אתמול", "שלשום", "הבוקר", "הצהריים", "הערב", "הלילה", "השבוע",
    )
    private val NOW = SlotWords.keys("עכשיו", "כרגע", "כעת")

    /** A wait between the steps is a step ("בעוד דקה"). */
    private val WAITS = SlotWords.keys("בעוד", "בתוך", "במשך", "מיד", "מייד")
    private val LEADING = SlotWords.keys("כל", "בכל", "בשעות", "באמצע")
    private val WEEK = SlotWords.keys("שבוע", "השבוע")
    private val LEADS_ON = SlotWords.keys("יום", "ביום", "ימי", "בימי", "ימים", "בימים", "כל", "בכל", "של", "עד", "ועד")
    private val ORDINALS = SlotWords.keys("בראשון", "בשני", "בשלישי", "ברביעי", "בחמישי", "בשישי")

    private val ONLY = SlotWords.keys("רק", "ורק")
    private val BUT = SlotWords.keys("אבל", "אך")
    private val NOT = SlotWords.keys("לא", "ולא", "אל", "אין")
    private val EXCEPT = SlotWords.keys("חוץ", "מלבד", "פרט", "למעט")
}
