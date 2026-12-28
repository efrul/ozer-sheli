package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue

/**
 * Two automations in one request (docs/platform/automation.md §2): "כשאני מגיע לעבודה תשתיק את הטלפון, וכשאני יוצא תגביר",
 * "תכבה את הוויפי כשאני יוצא מהבית ותדליק אותו כשאני חוזר". Only the words are split here; each half is then read as an
 * automation of its own.
 */
internal object TwoAutomations {
    /**
     * One way to cut a request in two: [first] is a whole automation, and the second is to do [action] at [clause] ("כשאני
     * יוצא").
     */
    class Halves(val first: String, val clause: String, val action: String) {
        val second: String get() = "$clause $action"
    }

    /** The ways to cut [text], none when it does not say "כש" twice. */
    fun halves(text: String): List<Halves> {
        val words = text.trim().split(SPACES)
        val whens = words.indices.filter { isWhen(words[it].removePrefix(AND)) }
        val (one, two) = whens.takeIf { it.size == 2 } ?: return emptyList()
        fun said(from: Int, to: Int) = words.subList(from, to).joinToString(" ").trimEnd(',', '.', ' ')
        return if (one == 0) {
            // "כשאני מגיע … תשתיק, | וכשאני יוצא | תגביר": where the second clause ends is not marked.
            val clause = whole(words, two) ?: return emptyList()
            listOf(Halves(said(0, two), said(two, clause).removePrefix(AND), said(clause, words.size)))
        } else {
            (one + 2 until two).filter { words[it].startsWith(AND) && words[it].length > SHORT }.map {
                Halves(said(0, it), said(two, words.size), said(it, two).removePrefix(AND))
            }
        }
    }

    /**
     * Whether [clause] says only that what started is over, or is so again, and not where or what: "כשאני יוצא", "כשאני
     * חוזר", "כשהוא מתנתק".
     */
    fun isOnlyBack(clause: String): Boolean {
        val words = clause.split(SPACES).map { it.trim(',') }
        val said = listOf(words.first().removePrefix(WHEN)) + words.drop(1)
        return said.last() in GOES && said.dropLast(1).all { it in WHO }
    }

    /** What happens when [trigger] is over, or is so again: leaving where one arrives, disconnecting what connects. */
    fun opposite(trigger: Interpretation): Interpretation? {
        OPPOSITES[trigger.toolId]?.let { return trigger.copy(toolId = it) }
        val state = trigger.params["state"] as? SlotValue.Enum ?: return null
        val other = STATES[state.id] ?: return null
        return trigger.copy(params = trigger.params + ("state" to SlotValue.Enum(other, state.raw)))
    }

    /** [action] with [thing] in place of its pronoun: "תדליק אותו" of "את הוויפי". */
    fun named(action: String, thing: String?): String =
        if (thing.isNullOrBlank()) action else action.split(SPACES).joinToString(" ") { if (it in IT) thing else it }

    /** The word after the clause that starts at [from]: the first order, or what comes after "כשאני יוצא" ("להגביר"). */
    private fun whole(words: List<String>, from: Int): Int? =
        (from + 1 until words.size).firstOrNull { ORDER.containsMatchIn(words[it]) }
            ?: (from + 1..minOf(words.size - 1, from + MAX_CLAUSE)).firstOrNull { end ->
                isOnlyBack(words.subList(from, end).joinToString(" ").removePrefix(AND))
            }

    private fun isWhen(word: String) = word.startsWith(WHEN) && word.length > WHEN.length + 1 && word !in NOT_WHEN

    private val SPACES = Regex("\\s+")
    private const val AND = "ו"
    private const val WHEN = "כש"
    private const val SHORT = 3
    private const val MAX_CLAUSE = 4

    /** Words that only start as "כש" does. */
    private val NOT_WHEN = setOf("כשר", "כשרה", "כשרים", "כשרות", "כשרון", "כישרון")

    /** A verb of a request in the future: "תגביר", "תדליקי". */
    private val ORDER = Regex("^ת[א-ת]{3,}$")
    private val WHO = setOf("אני", "אנחנו", "הוא", "היא", "זה", "הטלפון", "אותו", "אותה", "אותן", "אותם")
    private val IT = setOf("אותו", "אותה", "אותם", "אותן")
    private val GOES = setOf(
        "יוצא", "יוצאת", "יוצאים", "יוצאות", "עוזב", "עוזבת", "עוזבים", "חוזר", "חוזרת", "חוזרים", "חוזרות",
        "שב", "שבה", "מגיע", "מגיעה", "מגיעים", "מתנתק", "מתנתקת", "מתנתקים", "מנתק", "מנתקת", "מנתקים",
        "מתחבר", "מתחברת", "מחבר", "מחברת", "נכנס", "נכנסת", "נכנסים", "סוגר", "סוגרת", "סוגרים", "נגמר", "נגמרת",
    )
    private val STATES = mapOf(
        "connected" to "disconnected",
        "disconnected" to "connected",
        "on" to "off",
        "off" to "on",
    )
    private val OPPOSITES = listOf(
        "trigger.place.arrive" to "trigger.place.leave",
        "trigger.app.open" to "trigger.app.close",
        "trigger.event.start" to "trigger.event.end",
    ).flatMap { (one, other) -> listOf(one to other, other to one) }.toMap()
}
