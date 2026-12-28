package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.skills.Tool
import java.time.Duration
import java.time.LocalTime

/**
 * The words that tie a request to the one before it (docs/nlu/README.md, "הקשר ודיאלוג"): a correction ("לא,
 * בתשע", "בעצם מחר") changes a value of the last action, and a continuation ("ותוסיף גם לחם", "וגם ביצים") does the
 * same action again with the values it does not say.
 */
internal object DialogWords {
    /** Openings of a correction, longest first. "לא" alone is an answer, not a correction. */
    private val CORRECTION = listOf(
        listOf("לא", "התכוונתי"),
        listOf("לא", "סליחה"),
        listOf("סליחה", "התכוונתי"),
        listOf("התכוונתי"),
        listOf("בעצם"),
        listOf("לא"),
        listOf("סליחה"),
        listOf("תתקן"),
        listOf("תתקני"),
        listOf("תתקנו"),
    )

    /** Words that mark a continuation; they are dropped before the request is read. */
    private val ALSO = setOf("גם", "וגם", "ועוד")

    /** Date words, so a corrected time keeps the date it had unless the correction names one. */
    private val DATE_WORDS = setOf(
        "היום", "מחר", "מחרתיים", "הערב", "יום", "ביום", "שבוע", "בשבוע", "חודש", "לחודש", "בחודש", "ראשון", "שני",
        "שלישי", "רביעי", "חמישי", "שישי", "שבת", "בשבת", "ראשון", "בראשון", "בשני", "בשלישי", "ברביעי", "בחמישי",
        "בשישי", "שבוע הבא", "בעוד",
    )

    private fun words(text: String): List<String> =
        ParamValues.normalizeText(text).replace(',', ' ').split(' ').filter { it.isNotBlank() }

    /** What [text] corrects the last action to ("לא, בתשע" → "בתשע"), or null when it is not a correction. */
    fun correction(text: String): String? {
        val words = words(text)
        val opening = CORRECTION.firstOrNull { words.size > it.size && words.take(it.size) == it } ?: return null
        val said = words.drop(opening.size)
        // "התכוונתי למחר ולא להיום", "לא היום אלא מחר": only one of the two is what was meant.
        val not = if ("התכוונתי" in opening) said.indexOf("ולא") else -1
        val but = if (opening.first() == "לא") said.indexOf("אלא") else -1
        val meant = when {
            but > 0 && but < said.lastIndex -> said.drop(but + 1)
            not > 0 && not < said.lastIndex -> said.take(not)
            else -> said
        }
        val rest = meant.dropWhile { it == "ל" || it == "את" || it == "זה" }
        return rest.joinToString(" ").trimEnd('.', '!', '?').ifBlank { null }
    }

    /**
     * [text] without the marks of a continuation ("ותוסיף גם לחם" → "תוסיף לחם", "וגם ביצים" → "ביצים"), or null when
     * it does not continue the last request. A continuation starts with "גם", "וגם", "ועוד", or a ו before a word.
     */
    fun continuation(text: String): String? {
        val words = words(text)
        val first = words.firstOrNull() ?: return null
        val marked = first in ALSO || (first.length > 2 && first[0] == 'ו' && first[1] != 'ו')
        if (!marked) return null
        val stripped = words.mapIndexedNotNull { i, word ->
            when {
                word in ALSO -> null
                i == 0 -> word.drop(1)
                else -> word
            }
        }
        // "ועוד אחד לעשרים דקות" is another one, for twenty minutes.
        val another = stripped.size > 1 && stripped[0] in ANOTHER && words[0] in ALSO
        return stripped.drop(if (another) 1 else 0).joinToString(" ").trimEnd('.', '!', '?').ifBlank { null }
    }

    private val ANOTHER = setOf("אחד", "אחת")

    /** Openings of a question that asks the last one about something else: "מה עם מחר", "ומה בשבת". */
    private val ABOUT = listOf(
        listOf("ומה", "עם"),
        listOf("ומה", "לגבי"),
        listOf("ומה"),
        listOf("מה", "עם"),
        listOf("מה", "לגבי"),
    )

    /** What [text] asks the last question about instead ("ומה עם מחר" → "מחר", "ובשבת?" → "בשבת"), or null. */
    fun about(text: String): String? {
        val words = words(text).map { it.trimEnd('.', '!', '?') }.filter { it.isNotEmpty() }
        val opening = ABOUT.firstOrNull { words.size > it.size && words.take(it.size) == it }
        return if (opening != null) words.drop(opening.size).joinToString(" ") else continuation(text)
    }

    /** Requests for when the last thing was. */
    private val WHEN =
        setOf("מתי זה", "מתי זה יוצא", "מתי זה חל", "מתי זה יהיה", "באיזה יום זה", "באיזה תאריך זה", "באיזו שעה זה")

    /** Whether [text] asks when the thing of the last answer is: "מתי זה?". */
    fun asksWhen(text: String): Boolean = words(text).joinToString(" ").trimEnd('.', '!', '?').trim() in WHEN

    private val PERSON = setOf("אליו", "אליה", "אליהם", "אליהן", "לו", "לה", "להם", "להן")
    private val PLACE = setOf("לשם", "שם")
    private val THING = setOf("אותו", "אותה", "אותם", "אותן")

    /** Whether [word] stands for a person ("אליו") that was named before. */
    fun isPerson(word: String): Boolean = word in PERSON

    private val ANYONE = setOf("מישהו", "מישהי", "מישהו אחר", "כל אחד", "כולם", "אנשים", "כל אדם")

    /** Whether [name] is nobody in particular: "כשמישהו מתקשר" is whoever calls. */
    fun isAnyone(name: String): Boolean = name.trim() in ANYONE

    /** Whether [word] stands for a thing ("אותו") that was named before. */
    fun isThing(word: String): Boolean = word in THING

    /** Whether [word] stands for a place ("לשם") that was named before. */
    fun isPlace(word: String): Boolean = word in PLACE

    /** What [text] says before "לשם" at its end ("כמה זמן לשם" → "כמה זמן"), or null. */
    fun beforeThere(text: String): String? {
        val words = words(text)
        if (words.size < 2 || words.last().trimEnd('.', '!', '?') != "לשם") return null
        return words.dropLast(1).joinToString(" ")
    }

    /** What comes after "כן" in [text] ("כן, שלמה ארצי" → "שלמה ארצי"), or null. */
    fun afterYes(text: String): String? {
        val words = words(text)
        if (words.size < 2 || words.first() != "כן") return null
        return words.drop(1).joinToString(" ").trimEnd('.', '!', '?').ifBlank { null }
    }

    private val WHAT = Regex("""(?<=\S)\s*[.!?]\s*מה\s*\?*$""")

    /** [text] without a "מה?" of its own at the end, said to someone else: "תתקשרו לסבתא. מה?". */
    fun withoutWhat(text: String): String = text.replace(WHAT, "")

    private val MORE = setOf("עוד", "עוד קצת", "עוד פעם", "עוד טיפה", "קצת עוד", "שוב")

    /** Whether [text] asks for more of the same: "עוד קצת". */
    fun asksMore(text: String): Boolean = words(text).joinToString(" ").trimEnd('.', '!', '?').trim() in MORE

    /** The verb, the word for the last person or place, and the rest of "תשלחו לה הודעה"; null when it is not said so. */
    fun pointsBack(text: String): Triple<String, String, String>? {
        val words = words(text)
        val pronoun = words.getOrNull(1)?.trimEnd('.', '!', '?') ?: return null
        if (pronoun !in PERSON && pronoun !in PLACE && pronoun !in THING) return null
        return Triple(words[0], pronoun, words.drop(2).joinToString(" ").trimEnd('.', '!', '?'))
    }

    /** Words around the ones that ask for the same again: "תעשה את זה שוב פעם בבקשה". */
    private val AROUND_AGAIN =
        setOf("תעשה", "תעשי", "תעשו", "עשה", "עשי", "עשו", "לעשות", "את", "זה", "בבקשה", "אחת", "רגע")

    private val AGAIN = setOf("שוב", "שוב פעם", "עוד פעם", "עוד הפעם", "פעם נוספת", "עוד פעם שוב", "שוב עוד פעם")

    /** "שוב פעם", "תעשו את זה עוד פעם": what was done, once more. */
    fun isAgain(text: String): Boolean = bare(text, AROUND_AGAIN) in AGAIN

    /** Another step of what was just moved: the same way, down, or back, when it moved too far. */
    enum class Step { MORE, LESS, TOO_MUCH }

    private val AROUND_STEP = setOf("קצת", "טיפה", "טיפ-טיפה", "מעט", "הרבה", "בבקשה", "אפילו", "רגע")

    private val STEPS = mapOf(
        "עוד" to Step.MORE,
        "יותר" to Step.MORE,
        "עוד יותר" to Step.MORE,
        "פחות" to Step.LESS,
        "עוד פחות" to Step.LESS,
        "יותר מדי" to Step.TOO_MUCH,
        "יותר מידי" to Step.TOO_MUCH,
        "זה יותר מדי" to Step.TOO_MUCH,
        "זה יותר מידי" to Step.TOO_MUCH,
    )

    /** "עוד קצת", "קצת פחות", "יותר מדי", said of the volume or the brightness; null for any other text. */
    fun step(text: String): Step? = STEPS[bare(text, AROUND_STEP)]

    private fun bare(text: String, around: Set<String>): String =
        words(text).map { it.trimEnd('.', '!', '?') }.filterNot { it.isEmpty() || it in around }.joinToString(" ")

    /** Words that ask to keep an answer from now on. */
    private val ALWAYS = setOf("תמיד", "מעכשיו", "קבוע")

    /** The answer in [text] when it is to be kept ("תמיד בפרדס" → "בפרדס"), or null. */
    fun always(text: String): String? {
        val words = words(text)
        val rest = words.filterNot { it in ALWAYS }
        if (rest.size == words.size) return null
        return rest.joinToString(" ").trimEnd('.', '!', '?').ifBlank { null }
    }

    private val ASK = setOf("תשאל", "תשאלי", "תשאלו", "שאל", "שאלי", "שאלו", "לשאול")

    /** "תשאלו אותי בכל פעם": forget the answer that was kept. */
    fun asksEachTime(text: String): Boolean {
        val words = words(text).map { it.trimEnd('.', '!', '?') }
        val eachTime = words.zipWithNext().any { (a, b) -> (a == "כל" || a == "בכל") && b == "פעם" }
        return eachTime && words.any { it in ASK }
    }

    /** Whether [text] names a day, so a corrected date and time is not only a time. */
    fun mentionsDate(text: String): Boolean {
        val normalized = ParamValues.normalizeText(text)
        val words = words(text)
        return words.any { it in DATE_WORDS } || DATE_WORDS.any { ' ' in it && normalized.contains(it) } ||
            words.any { it.any(Char::isDigit) && ('.' in it || '/' in it) }
    }

    /** Words that say which half of the day a time is in, so it is not moved to the other half. */
    private val PART_OF_DAY = setOf("בבוקר", "בצהריים", "בצהרים", "הצהריים", "בערב", "בלילה", "לפנות", "אחהצ")

    /**
     * [time] or the same time twelve hours away, whichever is nearer to [old]: "לא, בתשע" after a reminder at 08:00
     * is 09:00, not 21:00. A time in 24-hour digits or with a part of the day ("בתשע בערב") stays as it is.
     */
    fun nearest(time: LocalTime, old: LocalTime, said: String): LocalTime {
        val words = words(said)
        if (words.any { it in PART_OF_DAY } || said.contains(Regex("""(1[3-9]|2[0-3]):\d\d"""))) return time
        val other = time.plusHours(12)
        fun distance(t: LocalTime): Long {
            val minutes = Math.abs(Duration.between(old, t).toMinutes())
            return minOf(minutes, 24 * 60 - minutes)
        }
        return if (distance(other) < distance(time)) other else time
    }

    /** "אחוז" or "%": a number said as a percent. */
    fun isPercent(text: String): Boolean = '%' in text || words(text).any { it == "אחוז" || it == "אחוזים" }

    /** The letter at the start of [text] that may be a prefix ("מ-300", "ל70", "במטרים"), or null. */
    fun leadingPrefix(text: String): Char? {
        val first = text.trim().split(' ').firstOrNull() ?: return null
        val rest = first.drop(1).removePrefix("-")
        return first.firstOrNull()?.takeIf {
            it in PREFIXES &&
                (rest.firstOrNull()?.isDigit() == true || rest.length > 1)
        }
    }

    /** [text] without its [leadingPrefix] and the maqaf after it. */
    fun withoutPrefix(text: String): String = text.trim().drop(1).removePrefix("-").trim()

    /**
     * How many of [tool]'s templates glue [prefix] to `{param}`: "ל{to}" glues ל, "(מ|מתוך ){of}" glues מ (an
     * alternative that ends in a space is a separate word, not a prefix). `{param!}`, which must be said, is the same.
     */
    fun gluedCount(tool: Tool, param: String, prefix: Char): Int {
        val slot = "{$param}"
        var count = 0
        for (written in tool.sentences?.he.orEmpty()) {
            val sentence = written.replace("!}", "}")
            var at = sentence.indexOf(slot)
            while (at > 0) {
                val before = sentence.substring(0, at)
                val glued = if (before.endsWith(")") || before.endsWith("]")) {
                    val open = before.lastIndexOfAny(charArrayOf('(', '['))
                    before.substring(open + 1, before.length - 1).split('|').any { it == prefix.toString() }
                } else {
                    before.lastOrNull() == prefix
                }
                if (glued) count++
                at = sentence.indexOf(slot, at + 1)
            }
        }
        return count
    }

    private const val PREFIXES = "מלבה"
}
