package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.assist.NamedThing
import io.github.efrul.ozersheli.assist.PhoneThings
import io.github.efrul.ozersheli.assist.RequestThings
import io.github.efrul.ozersheli.assist.Thing
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.engine.Availability
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.skills.Example
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.serialization.json.JsonPrimitive

/**
 * Which sentence of a tool can be asked on this phone (docs/design/screens.md §8): one whose contact, list, note or app
 * is here, or the same sentence with one that is ("תתקשרו לאמא" → "תתקשרו לדני"). A tool that cannot run here, and one
 * that has nothing here to be asked about, has none.
 */
internal class SentencesHere(
    private val registry: SkillRegistry,
    private val availability: Availability,
    private val things: PhoneThings,
    chosen: Map<String, String>,
    /** Whether a tool runs here ([Availability.runs]), which takes a while to ask of every tool. */
    val runs: (toolId: String) -> Boolean = availability::runs,
) {
    private val named = RequestThings(registry, availability, chosen)

    /** The first of [examples] that can be asked as it is; else the first that can with a name from here; else null. */
    suspend fun of(toolId: String, examples: List<Example>): String? {
        if (examples.isEmpty() || !runs(toolId)) return null
        val gone = ArrayList<Pair<Example, List<Gone>>>()
        for (example in examples) {
            val names = gone(toolId, example)
            if (names.isEmpty()) return example.text
            gone += example to names
        }
        return gone.firstNotNullOfOrNull { (example, names) ->
            names.fold(example.text as String?) { text, name -> text?.let { name.replaced(it) } }
        }
    }

    /** What [example] names and this phone does not have. */
    private suspend fun gone(toolId: String, example: Example): List<Gone> {
        val things = named.of(toolId, example.params).filterNot { this.things.has(it.thing, it.said, it.within) }
        val choices = registry.tool(toolId)?.tool?.params.orEmpty().keys.mapNotNull { param ->
            val id = (example.params[param] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val entry = registry.listEntries(toolId, param)?.firstOrNull { it.id == id } ?: return@mapNotNull null
            GoneChoice(entry, availability.choices(toolId, param)).takeIf { !availability.takes(toolId, param, id) }
        }
        return things.map(::GoneThing) + choices
    }

    private sealed interface Gone {
        /** [text] with a name that is here in its place; null when there is none, or the text does not say it. */
        suspend fun replaced(text: String): String?
    }

    private inner class GoneThing(private val named: NamedThing) : Gone {
        override suspend fun replaced(text: String): String? {
            if (named.param == null || named.said.isEmpty()) return null
            // "רשימת הקניות" → "רשימת המכולת": the article is the sentence's, and not a part of the name.
            val said = if (named.thing == Thing.LIST) HebrewText.stripArticle(named.said) else named.said
            return things.one(named.thing, named.within)?.let { renamed(text, said, it) }
        }
    }

    /** One of a list of the pack, such as an app to play in: "בספוטיפיי" → "במוזיקולט". */
    private class GoneChoice(private val entry: ListEntry, private val here: List<ListEntry>) : Gone {
        override suspend fun replaced(text: String): String? {
            val said = entry.synonyms.filter { holds(text, it) }.maxByOrNull { it.length } ?: return null
            val others = here.firstOrNull()?.synonyms.orEmpty()
            val other = others.firstOrNull { it.startsWith("ב") == said.startsWith("ב") } ?: return null
            return renamed(text, said, other)
        }
    }

    companion object {
        /**
         * [text] with [new] where it says [old]. A prefix letter stays, with a hyphen before what is not a Hebrew word
         * ("לאמא" → "ל-David"), and "ה" only before one word ("מרשימת הקניות" → "מרשימת דברים לטיול"). Null when [old]
         * is not a word of its own there.
         */
        internal fun renamed(text: String, old: String, new: String): String? {
            val at = placeOf(text, old) ?: return null
            val before = text.take(at)
            val prefix = before.takeLastWhile { it.isLetter() }
            val lead = when {
                prefix.isEmpty() -> before
                prefix == "ה" && (' ' in new || new.first() !in 'א'..'ת' || new.startsWith("ה")) -> before.dropLast(1)
                new.first() in 'א'..'ת' -> before
                else -> "$before-"
            }
            return lead + new + text.drop(at + old.length)
        }

        private fun holds(text: String, word: String): Boolean = placeOf(text, word) != null

        /** Where [text] says [word], after up to two prefix letters. */
        private fun placeOf(text: String, word: String): Int? = generateSequence(text.indexOf(word)) {
            text.indexOf(word, it + 1)
        }.takeWhile { it >= 0 }.firstOrNull { at ->
            val after = text.getOrNull(at + word.length)
            after?.isLetterOrDigit() != true && text.take(at).takeLastWhile { it.isLetterOrDigit() }.length <= 2
        }
    }
}
