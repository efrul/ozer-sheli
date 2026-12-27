package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Known
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * What the saved automations are called, for every request the assistant reads (U64, docs/nlu/stage1-rules.md §2.3):
 * "תפעילו את בוקר טוב" runs the automation by that name, and a name that is none leaves music first. An automation is
 * called what the user named it, what it does in words, and a command also by the words that run it. The same map until
 * the names change, and none (not known) until the automations first load.
 */
class KnownNamesIndex(
    automations: Flow<List<SavedAutomation>>,
    scope: CoroutineScope,
    /** The artists on the phone ([MusicNames]), or null while none is known. */
    private val artists: () -> InstalledApps? = { null },
) {
    @Volatile
    private var names: Map<String, InstalledApps> = emptyMap()

    init {
        scope.launch {
            automations
                .map { list -> list.flatMap(::called).map { it.trim() }.filter { it.isNotEmpty() }.distinct() }
                .distinctUntilChanged()
                .collect { called -> names = mapOf(Known.AUTOMATIONS to InstalledApps(called)) }
        }
    }

    fun known(): Map<String, InstalledApps> = artists()?.let { names + (Known.MUSIC to it) } ?: names

    private fun called(automation: SavedAutomation): List<String> =
        listOf(automation.name.orEmpty(), automation.title) + SaidCommands.phrases(automation)
}
