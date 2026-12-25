package io.github.efrul.ozersheli.ui.skills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.packs.SignatureStatus
import io.github.efrul.ozersheli.ui.packs.PackInstaller
import io.github.efrul.ozersheli.ui.packs.asSkill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

/**
 * "מה אפשר לבקש" (docs/design/screens.md §8): what can be asked on this phone, worked out again each time the screen
 * opens, since a list, a note or an app may have come or gone ([SkillsIndex.here]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SkillsViewModel(graph: AppGraph) : ViewModel() {
    val state: StateFlow<SkillsUiState> = graph.packStore.revision
        .flatMapLatest { graph.skills.here() }
        .map { SkillsUiState(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SkillsUiState())
}

/** A skill's page: what is known of its pack, then its sentences, then the answers of those that only read. */
@OptIn(ExperimentalCoroutinesApi::class)
class SkillDetailViewModel(private val graph: AppGraph, private val id: String) : ViewModel() {
    val installer = PackInstaller(graph, viewModelScope)
    private val refreshes = MutableStateFlow(0)

    private class Loaded(val skill: Skill?, val management: PackManagement?)

    private val loaded = graph.packStore.revision.transformLatest {
        val management = managementOf(id)
        val outline = graph.skills.outline().skill(id)
        val shown = outline?.let { graph.skills.here(it) } ?: graph.packStore.find(id)?.asSkill()
        emit(Loaded(shown, management?.copy(broken = outline == null)))
        emitAll(
            flow {
                val tested = graph.skills.catalog().skill(id)?.let { graph.skills.here(it) } ?: return@flow
                emit(Loaded(tested, management))
                emit(Loaded(graph.skills.withAnswers(tested), management))
            },
        )
    }

    val state: StateFlow<SkillDetailUiState> =
        combine(loaded, refreshes, graph.updates.state) { loaded, _, updates ->
            SkillDetailUiState(
                skill = loaded.skill,
                missing = loaded.skill == null,
                access = loaded.skill?.access.orEmpty().map { it to it.granted(graph.context, graph.capabilities) },
                update = updates.packs.firstOrNull { it.id == id },
                management = loaded.management,
            )
        }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SkillDetailUiState())

    /** What was allowed may have changed in the system's settings. */
    fun refresh() = refreshes.update { it + 1 }

    private fun managementOf(id: String): PackManagement? {
        val installed = graph.packStore.find(id) ?: return null
        return PackManagement(
            builtinVersion = BuiltinPacks.summaries(graph.context.assets, PackReader(graph.packVerifier))
                .firstOrNull { it.id == id }?.version,
            previousVersion = graph.packStore.previous(id)?.version,
            unsigned = installed.signature != SignatureStatus.VERIFIED,
        )
    }
}
