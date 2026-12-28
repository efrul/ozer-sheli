package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.ParamValues

/**
 * Two automations in one request (docs/platform/automation.md §2): "כשאני מגיע לעבודה תשתיק את הטלפון, וכשאני יוצא תגביר",
 * "תכבה את הוויפי כשאני יוצא מהבית ותדליק אותו כשאני חוזר"; or one that starts at each of two ([either]). Only the words
 * are split here; each half is then read as an automation of its own.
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
     * The ways to read [text], which says "או" once in its "כש", as the same thing done at each of two: "כשאני בעבודה או
     * בבית הכנסת תעבירו לשקט", "כשדני או אמא מתקשרים תגבירו את הצלצול". Where the two that "או" is between start and end is
     * not marked: what starts with the same letter ("**ב**עבודה או **ב**בית הכנסת"), all that comes after "כש" or after its
     * first word, and one word. The first of each pair is the same for all of those.
     */
    fun either(text: String): List<Pair<String, String>> {
        val words = text.trim().split(SPACES)
        val or = words.indexOf(OR).takeIf { it == words.lastIndexOf(OR) && it in 1 until words.size - 1 }
        val from = words.indices.firstOrNull { isWhen(words[it]) }
        if (or == null || from == null || from >= or) return emptyList()
        val next = words[or + 1]
        val start = next.first()
        val like = (from until or).lastOrNull { words[it].first() == start && start in STARTS_LIKE }
        val starts = listOfNotNull(like, from, from + 1, or - 1).distinct().filter { it < or }
        val order = (or + 1 until words.size).firstOrNull { ORDER.containsMatchIn(words[it]) } ?: words.size
        return (minOf(order, or + 1 + MAX_NAME) downTo or + 2).flatMap { end ->
            starts.map { at ->
                val when2 = if (at == from && !isWhen(next)) listOf(WHEN + next) else listOf(next)
                val rest = words.subList(end, words.size)
                val one = words.subList(0, or) + rest
                val other = words.subList(0, at) + when2 + words.subList(or + 2, end) + rest
                one.joinToString(" ") to other.joinToString(" ")
            }
        }
    }

    /** Whether [one] and [other] do the same, and not at the same time. */
    fun sameAtTwo(one: CompoundInterpretation, other: CompoundInterpretation): Boolean {
        fun said(parts: List<Interpretation?>) = parts.map { it?.toolId to it?.let { ParamValues.toJson(it.params) } }
        return said(one.steps) == said(other.steps) &&
            said(listOf(one.trigger) + one.conditions) != said(listOf(other.trigger) + other.conditions)
    }

    /**
     * Whether "או" is in a name or a text that [compound] was read with, or was left out of it with what comes after; or
     * is read as "and", which is never so: "בבוקר או בערב" as two conditions.
     */
    fun missesOr(compound: CompoundInterpretation): Boolean =
        compound.conditions.distinctBy { it.toolId }.size < compound.conditions.size ||
            (listOfNotNull(compound.trigger) + compound.conditions + compound.steps).any(::leftOr)

    private fun leftOr(part: Interpretation): Boolean =
        part.leftOut.isNotEmpty() || part.strange.isNotEmpty() || part.params.values.any { value ->
            (value is SlotValue.Text || value is SlotValue.Entity) && OR in value.raw.split(SPACES)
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
    private const val OR = "או"
    private const val WHEN = "כש"
    private const val SHORT = 3
    private const val MAX_CLAUSE = 4

    /** The most words of the second of two ([either]): "בבית הכנסת של הרב". */
    private const val MAX_NAME = 5

    /** The letters that two places are said with alike: "ב…", "ל…", "מ…", and "כש…" twice. */
    private const val STARTS_LIKE = "בלמכ"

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
