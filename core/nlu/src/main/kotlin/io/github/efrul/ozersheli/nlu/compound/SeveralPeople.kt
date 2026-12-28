package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue

/**
 * One message to several people: "תשלחו לאמא ולאבא שאני בדרך" is a message to each of them, one step after the other
 * (docs/nlu/stage1-rules.md §5).
 *
 * Only when the device knows each of the names and none that is all of them together ("דני ולאה" may be one contact),
 * and only for a request that says something to them, by a tool that asks before it runs: two calls cannot be made at
 * once, nor two chats opened.
 */
internal object SeveralPeople {
    /** The names that [reading] is to, two or more; null when it is to one, or one of them is not in [contacts]. */
    fun names(reading: Interpretation, contacts: InstalledApps): List<String>? {
        val to = contact(reading) ?: return null
        if (reading.missing.isNotEmpty() || reading.params.values.none { it is SlotValue.Text }) return null
        return names(to.query.split(' ').filter { it.isNotEmpty() }, contacts)
    }

    /** The [reading] of [text] once for each of [names], by [read]; null when one of them is read otherwise. */
    fun each(
        text: String,
        reading: Interpretation,
        names: List<String>,
        read: (String) -> Interpretation?,
    ): CompoundInterpretation? {
        val to = contact(reading)?.query ?: return null
        val at = text.indexOf(to).takeIf { it >= 0 } ?: return null
        val said = names.map { text.replaceRange(at, at + to.length, it) }
        val steps = said.map { one ->
            read(one)?.takeIf { it.toolId == reading.toolId && it.missing.isEmpty() } ?: return null
        }
        return CompoundInterpretation(
            kind = CompoundKind.IMMEDIATE,
            steps = steps,
            score = minOf(reading.score, steps.minOf { it.score }),
            said = said,
        )
    }

    private fun contact(reading: Interpretation): SlotValue.Entity? = reading.params.values
        .filterIsInstance<SlotValue.Entity>().singleOrNull { it.type == SlotType.CONTACT }

    /** The names in [words], "אמא ולאבא ולסבתא", when the device has a contact for each; null when it is one name. */
    private fun names(words: List<String>, contacts: InstalledApps): List<String>? {
        if (words.size < 2 || contacts.distance(words) != null) return null
        for (i in 1 until words.size) {
            val next =
                words[i].takeIf { it.startsWith(AND_TO) && it.length > AND_TO.length }?.drop(AND_TO.length) ?: continue
            if (contacts.distance(words.subList(0, i)) == null) continue
            val rest = listOf(next) + words.drop(i + 1)
            val others = if (contacts.distance(rest) != null) listOf(rest.joinToString(" ")) else names(rest, contacts)
            if (others != null) return listOf(words.subList(0, i).joinToString(" ")) + others
        }
        return null
    }

    private const val AND_TO = "ול"
}
