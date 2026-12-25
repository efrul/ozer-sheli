package io.github.efrul.ozersheli.ui.packs

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.packs.InstalledPack
import io.github.efrul.ozersheli.packs.PackTrust
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.skills.Skill
import io.github.efrul.ozersheli.ui.skills.SkillOrigin
import io.github.efrul.ozersheli.ui.skills.SkillTopic
import io.github.efrul.ozersheli.updates.PackUpdateItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** A pack in the list: [missing] is the first access it asks for that was not given, [broken] one this version cannot run. */
data class PackRow(val skill: Skill, val missing: Access? = null, val broken: Boolean = false)

/** The packs of one topic; [topic] is null for those the user added. */
data class PackGroup(val topic: SkillTopic?, val rows: List<PackRow>)

/** The packs screen (docs/design/screens.md §8): [groups] is null until the packs were read. */
data class PacksUiState(val groups: List<PackGroup>? = null, val updates: List<PackUpdateItem> = emptyList()) {
    val rows: List<PackRow> get() = groups.orEmpty().flatMap { it.rows }
    val missing: Int get() = rows.count { it.missing != null }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PacksViewModel(private val graph: AppGraph) : ViewModel() {
    val installer = PackInstaller(graph, viewModelScope)
    private val refreshes = MutableStateFlow(0)

    private val packs = graph.packStore.revision.mapLatest {
        Triple(
            graph.skills.outline(),
            BuiltinPacks.ids(graph.context.assets).toSet(),
            graph.packStore.installed(),
        )
    }

    val state: StateFlow<PacksUiState> =
        combine(packs, refreshes, graph.updates.state) { (catalog, builtin, installed), _, updates ->
            fun row(skill: Skill) =
                PackRow(skill, skill.access.firstOrNull { !it.granted(graph.context, graph.capabilities) })
            fun added(skill: Skill) = skill.origin == SkillOrigin.IMPORTED || skill.id !in builtin
            val broken = installed.filter { catalog.skill(it.id) == null }.map { PackRow(it.asSkill(), broken = true) }
            val own = broken + catalog.skills.filter(::added).map(::row)
            val topics = catalog.topics.map { topic ->
                PackGroup(topic, catalog.inTopic(topic.id).filterNot(::added).map(::row))
            }
            PacksUiState(
                groups = (listOf(PackGroup(null, own)) + topics).filter { it.rows.isNotEmpty() },
                updates = updates.packs,
            )
        }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PacksUiState())

    /** What was allowed may have changed in the system's settings. */
    fun refresh() = refreshes.update { it + 1 }

    fun read(uri: Uri) = installer.read(uri)

    fun updateAll() = installer.update(state.value.updates.filterNot { it.busy }.map { it.id })
}

/** An installed pack that the engine does not load, as a skill with nothing in it: it can still be removed. */
internal fun InstalledPack.asSkill(): Skill = Skill(
    id = id,
    name = name,
    summary = "",
    icon = null,
    topic = null,
    origin = if (trust == PackTrust.OFFICIAL) SkillOrigin.OFFICIAL else SkillOrigin.IMPORTED,
    version = version,
    permissions = emptyList(),
    tools = emptyList(),
    sentences = emptyList(),
)
