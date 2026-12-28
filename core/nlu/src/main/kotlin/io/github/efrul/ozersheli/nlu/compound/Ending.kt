package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.nlu.slots.HebrewDateTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewDurations
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType
import java.time.LocalDateTime

/**
 * What the end of a request says about how it ends (docs/nlu/stage1-rules.md §5): to put back what it changed ("תשתיק
 * את הטלפון כשאני מגיע לעבודה | ותחזיר כשאני יוצא"), or until when ("כל לילה באחת עשרה תשתיק את הטלפון | עד שש בבוקר"), or for how long ("תשתיק את הטלפון | לעשרים דקות").
 */
internal object Ending {
    /**
     * The token that the words to put back start at, when they are all that the request ends with: a verb ("ותחזיר"),
     * what comes back ("את הצליל", "למה שהיה"), and when: nothing, "אחר כך", or a clause that says an end and not
     * what of ("כשאני יוצא", "כשזה נגמר"). The clause may also come first ("וכשאני יוצא תחזיר"). Null without them.
     */
    fun putBack(tokens: List<Token>): Int? {
        val words = tokens.map { if (it.type == TokenType.PUNCT) "" else it.key }
        val verb = words.indices.lastOrNull { it > 0 && words[it].removePrefix("ו") in VERBS } ?: return null
        var at = verb + 1
        while (at < words.size && (words[at].isEmpty() || words[at] in BACK || words[at] in THINGS)) at++
        if (at < words.size && !isEnd(words, at, words.size)) return null
        // "תזכיר לי לקחת את הספר ולהחזיר אותו" is of what to remember: "ולהחזיר" is asked for only with when.
        val isInfinitive = words[verb].removePrefix("ו") in INFINITIVES
        if (isInfinitive && (at == words.size || words.take(verb).any { it in REMIND })) return null
        var start = verb
        if (at == words.size) {
            // "וכשאני יוצא תחזיר": the clause is the words before the verb.
            (verb - 1 downTo maxOf(1, verb - MAX_CLAUSE)).firstOrNull { isEnd(words, it, verb) }?.let { start = it }
        }
        // "ותחזיר את הצלצול" alone may be what to do then, and not the end of it.
        if (at == words.size && start == verb && words.drop(verb + 1).any { it in THINGS }) return null
        while (start > 1 && (words[start - 1].isEmpty() || words[start - 1] in LINKS)) start--
        return start.takeIf { it > 0 }
    }

    /** Whether the words from [from] to [to] are all when it ends: "בסוף", or "כשאני יוצא". */
    private fun isEnd(words: List<String>, from: Int, to: Int): Boolean {
        val said = words.subList(from, to).filter { it.isNotEmpty() }.toMutableList()
        if (said.joinToString(" ").removePrefix("ו") in AFTER) return true
        val first = said.firstOrNull() ?: return false
        val marker = WHEN.firstOrNull { first.startsWith(it) && first.length > it.length } ?: return false
        said[0] = first.removePrefix(marker)
        return said.last() in ENDS && said.dropLast(1).all { it in WHO }
    }

    /**
     * The token of an "עד" that the request ends with, before an hour or a time of the day, and nothing after it: "עד שש
     * בבוקר", "עד צאת השבת". Null when it says something else ("עד הסוף"), or starts the request.
     */
    fun until(tokens: List<Token>): Int? {
        val at = tokens.indexOfLast { it.key == UNTIL }
        val end = tokens.indices.lastOrNull { tokens[it].type != TokenType.PUNCT }?.plus(1) ?: return null
        if (at <= 0 || at + 1 >= end) return null
        val said = tokens.subList(at + 1, end).map { it.text }
        val isTime = HebrewTimes.parseClock(said, 0, said.size) != null ||
            ZmanTimes.phrases(said).any { it.first == 0 && it.last == said.size - 1 }
        return at.takeIf { isTime }
    }

    /**
     * The request [tokens] with the time to put back what it changes said as for how long it is changed: "תעביר לשקט | ובעוד
     * שעה תחזיר" and "תעביר לשקט | ותחזיר אחרי שעה" are "תעביר לשקט לשעה", and "ובשמונה תחזיר למה שהיה" is "עד שמונה". Null
     * when it says no such time, or names what comes back ("ואחרי שעה תחזיר את הצלצול"), which is a request of its own.
     */
    fun putBackLater(tokens: List<Token>): String? {
        val words = tokens.filter { it.type != TokenType.PUNCT }
        val keys = words.map { it.key }
        val verb = keys.indices.lastOrNull { it > 0 && keys[it].removePrefix("ו") in VERBS } ?: return null
        val at = (verb + 1 until keys.size).firstOrNull { keys[it] !in BACK } ?: keys.size
        val before = at == keys.size
        val first = if (before) {
            (verb - 1 downTo maxOf(1, verb - MAX_UNTIL)).firstOrNull { keys[it].startsWith("ו") } ?: return null
        } else {
            at
        }
        val time = (first until if (before) verb else keys.size).map { words[it].text }
        val start = if (before) time[0].drop(1) else time[0]
        val rest = time.drop(1)
        val long = when {
            HebrewNormalizer.key(start) in AFTER_THAT && rest.isNotEmpty() -> "ל${rest.joinToString(" ")}"
            start.startsWith("ב") && start.length > 2 -> (listOf(UNTIL, start.drop(1)) + rest).joinToString(" ")
            else -> return null
        }
        return (words.take(if (before) first else verb).map { it.text } + long).joinToString(" ")
    }

    /** For how long something is asked: the words from [first] to [last], and the [param] of the wait that they say. */
    class ForSoLong(val first: Int, val last: Int, val param: String, val value: SlotValue)

    /**
     * The words that say for how long, or until when, wherever they are in the request: "תשתיק את הטלפון | לעשרים דקות",
     * "תשתיק | עד שש | את הטלפון", "בשעה הקרובה | תשתיק…". Until when is after [now]. Null when there are none.
     */
    fun forSoLong(tokens: List<Token>, now: LocalDateTime, zmanim: Zmanim?): ForSoLong? {
        val words = tokens.map { it.text }
        for (i in tokens.indices) {
            val key = tokens[i].key
            if (key == UNTIL) {
                (minOf(words.size, i + 1 + MAX_UNTIL) downTo i + 2)
                    .firstNotNullOfOrNull { end -> until(words.subList(i + 1, end), now, zmanim)?.let { end to it } }
                    ?.let { (end, at) -> return ForSoLong(i, end - 1, UNTIL_PARAM, at) }
                continue
            }
            val named = key in FOR
            val from = if (named) i + 1 else i
            if (from >= words.size) continue
            val length = HebrewDurations.parsePrefix(words, from) ?: continue
            val coming = words.getOrNull(length.end)?.let(HebrewNormalizer::key) in COMING
            val last = if (coming) length.end else length.end - 1
            // "לשעה", and "בשעה" only when it is "בשעה הקרובה".
            if (!named && !key.startsWith("ל") && !(coming && key.startsWith("ב"))) continue
            val raw = words.subList(from, length.end).joinToString(" ").let { if (named) it else it.drop(1).trim() }
            return ForSoLong(i, last, DURATION_PARAM, SlotValue.Duration(length.seconds, raw))
        }
        return null
    }

    /**
     * The time after [now] that all of [words] say, after "עד"; null when they say none, or only a day. A zman is kept with
     * its ב ("בשקיעה"), as it is read again when an automation runs.
     */
    private fun until(words: List<String>, now: LocalDateTime, zmanim: Zmanim?): SlotValue.DateTime? {
        val said = HebrewDateTimes.saidWords(words, now, TimePreference.FUTURE)?.takeIf { !it.dayOnly }?.at
        if (said != null) return SlotValue.DateTime(said, words.joinToString(" ")).takeIf { said.isAfter(now) }
        val at = listOf("ב" + words[0]) + words.drop(1)
        return listOf(at, words).firstNotNullOfOrNull { read ->
            zmanim?.let { ZmanTimes.parseWords(read, now, it) }?.let { SlotValue.DateTime(it, read.joinToString(" ")) }
        }
    }

    /**
     * The token of a "בזמן" that says during what, to the end of the request: "תשתיק את הטלפון | בזמן פגישות". Null when
     * nothing comes after it ("להגיע בזמן"), or it starts the request.
     */
    fun during(tokens: List<Token>): Int? = tokens.indexOfLast { it.key in DURING }.takeIf {
        it > 0 && it < tokens.size - 1 &&
            tokens[it + 1].type == TokenType.WORD
    }

    /** Whether the request starts by saying during what ("בזמן פגישות תשתיק את הטלפון"). */
    fun startsDuring(tokens: List<Token>): Boolean = tokens.size > 2 && tokens[0].key in DURING

    private val DURING = keys("בזמן", "במהלך", "באמצע")

    private const val MAX_CLAUSE = 4
    private const val MAX_UNTIL = 6
    private const val UNTIL_PARAM = "until"
    private const val DURATION_PARAM = "duration"

    private fun keys(vararg words: String): Set<String> = words.map(HebrewNormalizer::key).toSet()

    private val UNTIL = HebrewNormalizer.key("עד")
    private val FOR = keys("למשך", "במשך", "לעוד")
    private val COMING = keys("הקרוב", "הקרובה", "הקרובות", "הקרובים", "הבאה", "הבאות")

    private val INFINITIVES = keys("להחזיר", "לשחזר")
    private val VERBS = INFINITIVES + keys(
        "תחזיר", "תחזירי", "תחזירו", "החזר", "החזירי", "החזירו", "שתחזיר", "שתחזירי", "שתחזירו",
        "תשחזר", "תשחזרי", "תשחזרו",
    )
    private val REMIND = keys("תזכיר", "תזכירי", "תזכירו", "תזכורת", "להזכיר")

    /** What comes back. A thing with a place of its own is none of these: "ותחזיר את הספר לספרייה". */
    private val BACK = keys(
        "לי", "לנו", "את", "אותו", "אותה", "אותם", "זה", "הכל", "הכול", "המצב", "חזרה", "בחזרה", "למה", "שהיה", "כמו",
        "למצב", "הקודם", "הרגיל", "לרגיל", "לקדמותו",
    )
    private val THINGS = keys(
        "הצליל", "הצלצול", "הקול", "העוצמה", "הווליום", "הטלפון", "הפנס", "הבהירות", "לצלצול", "לצליל",
    )

    private val AFTER_THAT = keys("בעוד", "אחרי", "לאחר", "כעבור", "עוד")
    private val LINKS = keys("ואז", "ואחר", "אחר", "כך", "ואחרי", "זה")
    private val AFTER = keys("בסוף", "בסיום") + setOf("אחר כך", "אחרי זה", "אחר כן").map(::spaced)
    private val WHEN = listOf("וכש", "כש", "ולכש", "לכש")
    private val WHO =
        keys(
            "אני", "אנחנו", "הוא", "היא", "הם", "זה", "הטלפון", "האירוע", "הפגישה", "השיחה",
            "אותן", "אותם", "אותו", "אותה",
        )

    /** An end of what started: leaving, disconnecting, or being over. Going home is the start of something else. */
    private val ENDS = keys(
        "יוצא", "יוצאת", "יוצאים", "יוצאות", "אצא", "נצא", "עוזב", "עוזבת", "עוזבים", "עוזבות", "אעזוב", "נעזוב",
        "מתנתק", "מתנתקת", "מתנתקים", "אתנתק", "יתנתק", "מנתק", "מנתקת", "מנתקים", "אנתק", "ננתק",
        "נגמר", "נגמרת", "ייגמר", "תיגמר", "מסתיים", "מסתיימת", "יסתיים", "תסתיים", "סוגר", "סוגרת", "אסגור",
        "מסיים", "מסיימת", "מסיימים", "אסיים", "נסיים",
    )

    private fun spaced(text: String): String = text.split(' ').joinToString(" ") { HebrewNormalizer.key(it) }
}
