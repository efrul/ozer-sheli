package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Known
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The names of the saved automations, for every request the assistant reads (U64, docs/nlu/stage1-rules.md §2.3):
 * "תפעילו את בוקר טוב" runs the automation by that name, and a name that is none leaves music first. The same map until
 * the names change, and none (not known) until the automations first load.
 */
class KnownNamesIndex(automations: Flow<List<SavedAutomation>>, scope: CoroutineScope) {
    @Volatile
    private var names: Map<String, InstalledApps> = emptyMap()

    init {
        scope.launch {
            automations
                .map { list -> list.map { it.title.trim() }.filter { it.isNotEmpty() }.distinct() }
                .distinctUntilChanged()
                .collect { titles -> names = mapOf(Known.AUTOMATIONS to InstalledApps(titles)) }
        }
    }

    fun known(): Map<String, InstalledApps> = names
}
