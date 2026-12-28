package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.slots.HebrewTimes

/** Other words for what an automation waits for, before the request is read (docs/platform/automation.md §3.1). */
internal object SaidTrigger {
    /** A request that runs [length] after its trigger, and [rest]: the same request, when the trigger happens. */
    class After(val length: String, val rest: String)

    /**
     * The ways to read a while after something in [text]: "חמש דקות אחרי שאני יוצא מהבית תכבה וויפי" is "כשאני יוצא
     * מהבית תכבה וויפי" after "חמש דקות". The longest while is first.
     */
    fun after(text: String): List<After> {
        val words = text.trim().split(SPACES)
        val at = words.indexOfFirst { it in AFTER }
        val next = words.getOrNull(at + 1) ?: return emptyList()
        if (at < 1 || !next.startsWith("ש") || next.length <= SHORT || next in NOT_THAT) return emptyList()
        val clause = listOf("כ$next") + words.drop(at + 2)
        return (maxOf(0, at - LONGEST) until at).map { from ->
            After(words.subList(from, at).joinToString(" "), (words.take(from) + clause).joinToString(" "))
        }
    }

    /**
     * The ways to read [text] with the hours that it ends with before its "כל", where a trigger says them: "כל חצי שעה
     * תזכיר לי לשתות מים בין שמונה לעשר" is "בין שמונה לעשר כל חצי שעה תזכיר לי לשתות מים". None when it does not end
     * with hours.
     */
    fun hoursFirst(text: String): List<String> {
        val words = text.trim().split(SPACES)
        val every = words.indexOfFirst { it in EVERY }.takeIf { it >= 0 } ?: return emptyList()
        return hours(words).filter { it > every + 1 }.flatMap { at ->
            val hours = words.drop(at)
            // "עד שמונה בערב" is from the morning.
            val said = if (hours[0] == UNTIL) listOf(MORNING) + hours else hours
            val asked = words.take(every)
            // How often is "כל חצי שעה" or "כל שעה", and may stand between the words of what is asked.
            val often = LENGTHS.map { every + it }
                .filter { it <= at && asked.isNotEmpty() && words[it - 1] in LENGTH_ENDS }
            (
                often.map { said + words.subList(every, it) + asked + words.subList(it, at) } +
                    listOf(asked + said + words.subList(every, at))
                ).distinct()
        }.map { it.joinToString(" ") }
    }

    /** The words that "בין שמונה לעשר", "משמונה בבוקר עד עשר" or "עד עשר" may start at, at the end of [words]. */
    private fun hours(words: List<String>): List<Int> {
        val near = maxOf(0, words.size - HOURS)
        val between = words.indexOfLast { it in BETWEEN }
        if (between >= near && words.drop(between + 2).any { it.startsWith("ל") || it == UNTIL }) return listOf(between)
        val until = words.indexOfLast { it == UNTIL }.takeIf { it >= near && it < words.size - 1 } ?: return emptyList()
        // "מתשע עד חמש", "מתשע בבוקר עד חמש"; and "לשתות מים עד חמש", which has no hour before it.
        return (until - 1 downTo maxOf(0, until - 2)).filter { words[it].startsWith("מ") } + until
    }

    /**
     * [text] with what is on or off in place of its pronoun: "אם הוויפי דלוק תכבה אותו" is to turn off "את הוויפי".
     * Only after a verb that turns on or off: in "כשהמסך דלוק תפתח את הקובץ ותמחק אותו" it is the file. The same [text]
     * when it says no such thing.
     */
    fun named(text: String): String {
        val on = ON.find(text) ?: return text
        val (thing, _, rest) = on.destructured
        return text.replaceRange(on.groups[REST]!!.range, SWITCHED.replaceFirst(rest, "$1 את $thing"))
    }

    /**
     * [text] with two hours that one thing is between in the words of a condition: "אחרי שמונה ולפני עשר" is "בין שמונה
     * לעשר", and not eight minutes later. The same [text] when it says no such hours.
     */
    fun between(text: String): String {
        val words = text.trim().split(SPACES)
        for (at in words.indices.filter { words[it].removePrefix("ו") in AFTER }) {
            val from = hourAt(words, at + 1) ?: continue
            if (words.getOrNull(from) !in ENDS) continue
            val to = hourAt(words, from + 1) ?: continue
            val last = words[from + 1].let { if (it.first().isDigit()) "ל-$it" else "ל$it" }
            val and = if (words[at].startsWith("ו")) "ו" else ""
            return (
                words.take(at) + "${and}בין" + words.subList(at + 1, from) + last + words.subList(from + 2, to) +
                    words.drop(to)
                ).joinToString(" ")
        }
        return text
    }

    /** Where the hour that starts at [from] ends, the longest one; null when none does. */
    private fun hourAt(words: List<String>, from: Int): Int? = (minOf(words.size, from + HOUR_WORDS) downTo from + 1)
        .firstOrNull { HebrewTimes.parseClock(words.subList(from, it).joinToString(" ").trimEnd(',')) != null }

    private val SPACES = Regex("\\s+")
    private val AFTER = setOf("אחרי", "לאחר")

    /** Words that start with a ש of their own, after which there is no clause: "שעה אחרי שבת". */
    private val NOT_THAT =
        setOf("שבת", "שקיעה", "שמונה", "שבע", "שתיים", "שלוש", "שעה", "שיחה", "שיעור", "שחרית", "שינה")
    private const val SHORT = 2

    /** What the later of two hours comes after ([between]), and the most words of an hour ("שמונה וחצי בערב"). */
    private val ENDS = setOf("ולפני", "לפני", "ועד", "עד")
    private const val HOUR_WORDS = 4
    private const val LONGEST = 5

    private val EVERY = setOf("כל", "מדי")
    private val BETWEEN = setOf("בין", "מבין")
    private const val UNTIL = "עד"
    private const val MORNING = "משמונה בבוקר"
    private const val HOURS = 7
    private val LENGTHS = listOf(3, 2)
    private val LENGTH_ENDS = setOf("שעה", "שעות", "שעתיים", "דקות", "וחצי", "ורבע", "עגולה")

    private const val REST = 3
    private val ON = Regex("(?:^|\\s)(?:ו|ש|כש)?(ה[א-ת׳']{3,}) (דלוק|דלוקה|פועל|פועלת|מופעל|כבוי|כבויה)(\\s.*)$")
    private const val SWITCHES = "תכבה|תכבי|תכבו|לכבות|תדליקי?|תדליקו|להדליק|תפעילי?|תפעילו|להפעיל"
    private val SWITCHED = Regex("((?:^|\\s)ו?(?:$SWITCHES)) (?:אותו|אותה)(?=\\s|$)")
}
