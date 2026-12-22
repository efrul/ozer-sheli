package io.github.efrul.ozersheli.ui.lists

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.executors.ItemSplitter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class ListsUiState(
    val lists: List<TaskListWithItems> = emptyList(),
    /** The list that is open, and in both views the one that the pill at the bottom adds to. */
    val current: TaskListWithItems? = null,
    /** A card for each list; otherwise one list at a time. */
    val asCards: Boolean = false,
    /** [current] was opened from its card, and "back" returns to the cards. */
    val fromCard: Boolean = false,
    val loading: Boolean = true,
) {
    /** The items of [current], sorted once for a state and not on every read. */
    val open: List<ListItem> by lazy { current?.open.orEmpty() }
    val done: List<ListItem> by lazy { current?.done.orEmpty() }
}

internal val TaskListWithItems.open: List<ListItem> get() = sortedItems.filterNot { it.done }
internal val TaskListWithItems.done: List<ListItem> get() = sortedItems.filter { it.done }

/** The lists screen; with [start], opened on that list (from the dashboard, a widget or an answer). */
class ListsViewModel(private val graph: AppGraph, private val start: Long? = null) : ViewModel() {
    private val selected = MutableStateFlow(start)

    /** One list is shown although the cards were chosen: it was opened from its card, or the screen was opened on it. */
    private val opened = MutableStateFlow(start != null)

    val state: StateFlow<ListsUiState> = combine(
        graph.lists.all,
        graph.settings.listsAsCards,
        selected,
        opened,
    ) { lists, cards, id, opened ->
        ListsUiState(
            lists = lists,
            current = lists.firstOrNull { it.list.id == id } ?: lists.firstOrNull(),
            asCards = cards && !opened,
            fromCard = cards && opened && start == null,
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListsUiState())

    /** The view the top bar switches to, which stays for the next time. */
    fun showAsCards(cards: Boolean) {
        opened.value = false
        viewModelScope.launch { graph.settings.setListsAsCards(cards) }
    }

    fun select(id: Long) {
        selected.value = id
    }

    fun openFromCard(id: Long) {
        selected.value = id
        opened.value = true
    }

    fun backToCards() {
        opened.value = false
    }

    /** Opens the list of this name, a new one when there is none. */
    fun create(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { openFromCard(graph.lists.findOrCreate(name).first.id) }
    }

    /** Typed items: one per comma or line, as written ("חלב וביצים" stays one item). */
    fun add(text: String) {
        addItems(text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() })
    }

    /** Spoken items, split as the assistant splits them: "חלב, ביצים ולחם" is three (the design review, D27). */
    fun addSpoken(text: String) {
        addItems(ItemSplitter.split(text))
    }

    private fun addItems(items: List<String>) {
        val list = state.value.current?.list?.id ?: return
        if (items.isEmpty()) return
        viewModelScope.launch { graph.lists.addItems(list, items) }
    }

    fun toggle(item: ListItem) {
        viewModelScope.launch { graph.lists.setDone(item.id, !item.done) }
    }

    fun remove(item: ListItem) {
        viewModelScope.launch { graph.lists.removeItems(listOf(item)) }
    }

    /** Puts a removed item back as it was ("ביטול" in the snackbar). */
    fun restore(item: ListItem) {
        viewModelScope.launch { graph.lists.restoreItems(listOf(item)) }
    }

    /** The open items of the list in their new order, after a drag or a TalkBack move. */
    fun reorder(list: Long, ids: List<Long>) {
        viewModelScope.launch { graph.lists.reorder(list, ids) }
    }

    fun clearDone(list: Long) {
        viewModelScope.launch { graph.lists.clearDone(list) }
    }

    fun rename(list: Long, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { graph.lists.renameList(list, name) }
    }

    fun setPinned(list: Long, pinned: Boolean) {
        viewModelScope.launch { graph.lists.setPinned(list, pinned) }
    }

    fun delete(list: Long) {
        if (state.value.fromCard) backToCards()
        viewModelScope.launch { graph.lists.deleteList(list) }
    }
}
