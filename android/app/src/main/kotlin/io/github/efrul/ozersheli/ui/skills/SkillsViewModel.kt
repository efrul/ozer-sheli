package io.github.efrul.ozersheli.ui.skills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The skills screen and its lists (docs/design/screens.md §8): the catalog of [SkillsIndex]. */
class SkillsViewModel(private val graph: AppGraph) : ViewModel() {
    private val mutableState = MutableStateFlow(SkillsUiState())
    val state: StateFlow<SkillsUiState> = mutableState.asStateFlow()

    init {
        refresh()
    }

    /** Loads the catalog again: history may have new requests ("עוד לא נוסו"), and packs may have changed. */
    fun refresh() {
        viewModelScope.launch { mutableState.value = SkillsUiState(graph.skills.catalog()) }
    }
}

/** A skill's page: the skill, then the answers of its sentences that only read. */
class SkillDetailViewModel(private val graph: AppGraph, private val id: String) : ViewModel() {
    private val mutableState = MutableStateFlow(SkillDetailUiState())
    val state: StateFlow<SkillDetailUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val skill = graph.skills.catalog().skill(id)
            if (skill == null) {
                mutableState.value = SkillDetailUiState(missing = true)
                return@launch
            }
            mutableState.value = SkillDetailUiState(skill)
            mutableState.value = SkillDetailUiState(graph.skills.withAnswers(skill))
        }
    }
}
