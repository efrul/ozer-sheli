package io.github.efrul.ozersheli.ui.lists

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.executors.ItemSplitter
import io.github.efrul.ozersheli.surfaces.DictationPlace
import io.github.efrul.ozersheli.surfaces.DictationShortcuts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class ListsUiState(
    val lists: List<TaskListWithItems> = emptyList(),
    /** The list that is open, or was open last. */
    val current: TaskListWithItems? = null,
    /** A card for each list; otherwise one list at a time. */
    val asCards: Boolean = false,
    /** [current] was opened from its card, and "back" returns to the cards. */
    val fromCard: Boolean = false,
    /** The list whose add row is to open its keyboard: a new one, or one opened to add to it. */
    val addTo: Long? = null,
    val loading: Boolean = true,
) {
    /** The items of [current], sorted once for a state and not on every read. */
    val open: List<ListItem> by lazy { current?.open.orEmpty() }
    val done: List<ListItem> by lazy { current?.done.orEmpty() }
}

internal val TaskListWithItems.open: List<ListItem> get() = sortedItems.filterNot { it.done }
internal val TaskListWithItems.done: List<ListItem> get() = sortedItems.filter { it.done }

/**
 * The lists screen; with [start], opened on that list (from the dashboard, a widget or an answer), and with [add] too,
 * to add to it.
 */
class ListsViewModel(private val graph: AppGraph, private val start: Long? = null, add: Boolean = false) : ViewModel() {
    private val selected = MutableStateFlow(start)

    /** One list is shown although the cards were chosen: it was opened from its card, or the screen was opened on it. */
    private val opened = MutableStateFlow(start != null)

    private val addTo = MutableStateFlow(start.takeIf { add })

    val state: StateFlow<ListsUiState> = combine(
        graph.lists.all,
        graph.settings.listsAsCards,
        selected,
        opened,
        addTo,
    ) { lists, cards, id, opened, addTo ->
        ListsUiState(
            lists = lists,
            current = lists.firstOrNull { it.list.id == id } ?: lists.firstOrNull(),
            asCards = cards && !opened,
            fromCard = cards && opened && start == null,
            addTo = addTo,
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

    fun openFromCard(id: Long, add: Boolean = false) {
        selected.value = id
        opened.value = true
        if (add) addTo.value = id
    }

    fun addShown() {
        addTo.value = null
    }

    fun backToCards() {
        opened.value = false
    }

    /** Opens the list of this name, a new one when there is none; what comes next is an item in it. */
    fun create(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { openFromCard(graph.lists.findOrCreate(name).first.id, add = true) }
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

    fun check(items: List<ListItem>, done: Boolean) {
        viewModelScope.launch { graph.lists.setDone(items, done) }
    }

    fun remove(items: List<ListItem>) {
        viewModelScope.launch { graph.lists.removeItems(items) }
    }

    /** Puts removed items back as they were ("ביטול" in the snackbar). */
    fun restore(items: List<ListItem>) {
        viewModelScope.launch { graph.lists.restoreItems(items) }
    }

    /** Puts items as they were before a change ("ביטול" in the snackbar). */
    fun putBack(items: List<ListItem>) {
        viewModelScope.launch { graph.lists.putBack(items) }
    }

    /** One more of [item], or one less. */
    fun step(item: ListItem, up: Boolean) {
        viewModelScope.launch { graph.lists.stepQuantity(item.id, up) }
    }

    /** The new name and quantity of an item. */
    fun save(item: ListItem) {
        viewModelScope.launch { graph.lists.updateItem(item) }
    }

    fun move(items: List<ListItem>, to: Long) {
        viewModelScope.launch { graph.lists.moveItems(items, to) }
    }

    fun moveToNew(items: List<ListItem>, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { graph.lists.moveItems(items, graph.lists.findOrCreate(name).first.id) }
    }

    /** The open items of the list in their new order, after a drag or a TalkBack move. */
    fun reorder(list: Long, ids: List<Long>) {
        viewModelScope.launch { graph.lists.reorder(list, ids) }
    }

    fun rename(list: Long, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            graph.lists.renameList(list, name)
            DictationShortcuts.rename(graph.context, DictationPlace(DictationPlace.Kind.LIST, list, name))
        }
    }

    fun setPinned(list: Long, pinned: Boolean) {
        viewModelScope.launch { graph.lists.setPinned(list, pinned) }
    }

    fun delete(list: Long) {
        if (state.value.fromCard) backToCards()
        viewModelScope.launch {
            graph.lists.deleteList(list)
            DictationShortcuts.disable(graph.context, DictationPlace(DictationPlace.Kind.LIST, list, ""))
        }
    }
}
