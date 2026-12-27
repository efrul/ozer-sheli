package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Known
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The names the user gave, for every request the assistant reads (U64, docs/nlu/stage1-rules.md §2.4). An automation:
 * "תפעילו את בוקר טוב" runs the one by that name, and a name that is none leaves music first. It is called what the user
 * named it, what it does in words, and a command also by the words that run it. A list and the title of a note:
 * "תוסיפו לסידורים לקנות מתנה". The same map until the names change, and none (not known) until all of them first load.
 *
 * @param lists the names of the lists.
 */
class KnownNamesIndex(
    automations: Flow<List<SavedAutomation>>,
    scope: CoroutineScope,
    /** The artists on the phone ([MusicNames]), or null while none is known. */
    private val artists: () -> InstalledApps? = { null },
    lists: Flow<List<String>> = flowOf(emptyList()),
    notes: Flow<List<Note>> = flowOf(emptyList()),
) {
    @Volatile
    private var names: Map<String, InstalledApps> = emptyMap()

    init {
        scope.launch {
            combine(
                automations.map { list -> list.flatMap(::called) }.named(),
                lists.map { it.withoutArticle() }.named(),
                // The last one is a name that every note has in turn ("לפתק האחרון").
                notes.map { list -> list.map { it.title }.withoutArticle() + LAST_NOTE }.named(),
            ) { automation, list, note ->
                mapOf(Known.AUTOMATIONS to automation, Known.LISTS to list, Known.NOTES to note)
            }.collect { names = it }
        }
    }

    fun known(): Map<String, InstalledApps> = artists()?.let { names + (Known.MUSIC to it) } ?: names

    private fun called(automation: SavedAutomation): List<String> =
        listOf(automation.name.orEmpty(), automation.title) + SaidCommands.phrases(automation)

    /** Each kind is compared by itself: a note that is typed does not build the names of the automations again. */
    private fun Flow<List<String>>.named(): Flow<InstalledApps> =
        map { list -> list.map { it.trim() }.filter { it.length > 1 }.distinct() }
            .distinctUntilChanged()
            .map(::InstalledApps)

    /** A name with an article is said after a letter without it: "הבית" of "תוסיפו לבית". */
    private fun List<String>.withoutArticle(): List<String> =
        flatMap { name -> listOfNotNull(name, name.trim().removePrefix("ה").takeIf { it.length > 2 }) }

    private companion object {
        const val LAST_NOTE = "האחרון"
    }
}
