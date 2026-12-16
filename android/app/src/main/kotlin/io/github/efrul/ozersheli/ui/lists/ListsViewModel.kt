package io.github.efrul.ozersheli.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ListsUiState(val lists: List<ListSummary> = emptyList(), val loading: Boolean = true)

class ListsViewModel(private val graph: AppGraph) : ViewModel() {
    val state: StateFlow<ListsUiState> = graph.lists.summaries
        .map { ListsUiState(it, loading = false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListsUiState())

    fun create(name: String, onCreated: (Long) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch { onCreated(graph.lists.findOrCreate(name).first.id) }
    }
}

data class ListDetailUiState(val list: TaskListWithItems? = null, val loading: Boolean = true) {
    val open: List<ListItem> get() = list?.sortedItems?.filterNot { it.done }.orEmpty()
    val done: List<ListItem> get() = list?.sortedItems?.filter { it.done }.orEmpty()
}

class ListDetailViewModel(private val graph: AppGraph, private val listId: Long) : ViewModel() {
    val state: StateFlow<ListDetailUiState> = graph.lists.observe(listId)
        .map { ListDetailUiState(it, loading = false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListDetailUiState())

    fun add(text: String) {
        val items = text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }
        if (items.isEmpty()) return
        viewModelScope.launch { graph.lists.addItems(listId, items) }
    }

    fun toggle(item: ListItem) {
        viewModelScope.launch { graph.lists.setDone(item.id, !item.done) }
    }

    fun remove(item: ListItem) {
        viewModelScope.launch { graph.lists.removeItems(listOf(item)) }
    }

    fun clearDone() {
        viewModelScope.launch { graph.lists.clearDone(listId) }
    }

    fun rename(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { graph.lists.renameList(listId, name) }
    }

    fun setPinned(pinned: Boolean) {
        viewModelScope.launch { graph.lists.setPinned(listId, pinned) }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            graph.lists.deleteList(listId)
            onDone()
        }
    }
}
