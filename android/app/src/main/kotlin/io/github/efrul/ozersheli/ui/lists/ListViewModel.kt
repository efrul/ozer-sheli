package io.github.efrul.ozersheli.ui.lists

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.executors.ItemSplitter
import io.github.efrul.ozersheli.surfaces.DictationPlace
import io.github.efrul.ozersheli.surfaces.DictationShortcuts
import io.github.efrul.ozersheli.ui.common.Dictated
import io.github.efrul.ozersheli.ui.common.DictatedWords
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Immutable
data class ListUiState(
    /** The list; null while it is read, and when it is gone. */
    val current: TaskListWithItems? = null,
    /** The other lists, which items are moved to. */
    val others: List<TaskList> = emptyList(),
    /** The add row is to open its keyboard: the list is new, or was opened to add to it. */
    val adding: Boolean = false,
    val loading: Boolean = true,
) {
    /** The items of [current] in their order, sorted once for a state and not on every read. */
    val items: List<ListItem> by lazy { current?.sortedItems.orEmpty() }
    val open: List<ListItem> by lazy { current?.open.orEmpty() }
    val done: List<ListItem> by lazy { current?.done.orEmpty() }
}

internal val TaskListWithItems.open: List<ListItem> get() = sortedItems.filterNot { it.done }
internal val TaskListWithItems.done: List<ListItem> get() = sortedItems.filter { it.done }

/** The page of the list [id]; with [add], to add to it. */
class ListViewModel(private val graph: AppGraph, private val id: Long, add: Boolean = false) : ViewModel() {
    private val adding = MutableStateFlow(add)

    val state: StateFlow<ListUiState> = combine(graph.lists.all, adding) { lists, adding ->
        ListUiState(
            current = lists.firstOrNull { it.list.id == id },
            others = lists.map { it.list }.filter { it.id != id },
            adding = adding,
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListUiState())

    fun addShown() {
        adding.value = false
    }

    /** Typed items: one per comma or line, as written ("חלב וביצים" stays one item). */
    fun add(text: String) {
        addItems(text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() })
    }

    /**
     * What was dictated: items, split as the assistant splits them, so that "חלב, ביצים ולחם" is three (the design
     * review, D27), or a correction of the last one.
     */
    fun dictated(said: Dictated) {
        when (said) {
            is Dictated.Words -> addItems(ItemSplitter.split(said.text))

            Dictated.DropWord -> correct { item ->
                val left = DictatedWords.withoutLastWord(item.text)
                if (left.isBlank()) {
                    graph.lists.removeItems(listOf(item))
                    added -= item.id
                } else {
                    graph.lists.updateItem(item.copy(text = left))
                }
            }

            Dictated.DropLine -> correct { item ->
                graph.lists.removeItems(listOf(item))
                added -= item.id
            }

            Dictated.Stop -> Unit
        }
    }

    /** What was added here, typed or said, the last one last: only that is corrected by voice. */
    private val added = mutableListOf<Long>()

    private fun correct(change: suspend (ListItem) -> Unit) = change {
        val items = graph.lists.all.first().firstOrNull { it.list.id == id }?.open.orEmpty().associateBy { it.id }
        added.lastOrNull { it in items }?.let { change(items.getValue(it)) }
    }

    private fun addItems(items: List<String>) {
        if (items.isEmpty() || state.value.current == null) return
        change { added += graph.lists.addItems(id, items).map { it.id } }
    }

    fun toggle(item: ListItem) = change { graph.lists.setDone(item.id, !item.done) }

    fun check(items: List<ListItem>, done: Boolean) = change { graph.lists.setDone(items, done) }

    fun remove(items: List<ListItem>) = change { graph.lists.removeItems(items) }

    /** Puts removed items back as they were ("ביטול" in the snackbar). */
    fun restore(items: List<ListItem>) = change { graph.lists.restoreItems(items) }

    /** Puts items as they were before a change ("ביטול" in the snackbar). */
    fun putBack(items: List<ListItem>) = change { graph.lists.putBack(items) }

    /** One more of [item], or one less. */
    fun step(item: ListItem, up: Boolean) = change { graph.lists.stepQuantity(item.id, up) }

    /** The new name and quantity of an item. */
    fun save(item: ListItem) = change { graph.lists.updateItem(item) }

    fun move(items: List<ListItem>, to: Long) = change { graph.lists.moveItems(items, to) }

    fun moveToNew(items: List<ListItem>, name: String) {
        if (name.isBlank()) return
        change { graph.lists.moveItems(items, graph.lists.findOrCreate(name).first.id) }
    }

    /** The items of the list in their new order, after a drag or a TalkBack move. */
    fun reorder(list: Long, ids: List<Long>) = change { graph.lists.reorder(list, ids) }

    fun rename(list: Long, name: String) {
        if (name.isBlank()) return
        change {
            graph.lists.renameList(list, name)
            DictationShortcuts.rename(graph.context, DictationPlace(DictationPlace.Kind.LIST, list, name))
        }
    }

    fun setPinned(list: Long, pinned: Boolean) = change { graph.lists.setPinned(list, pinned) }

    fun delete(list: Long) = change {
        graph.lists.deleteList(list)
        DictationShortcuts.disable(graph.context, DictationPlace(DictationPlace.Kind.LIST, list, ""))
    }

    /**
     * One after another, as they were asked for: what undoes a change waits for it. Not in the page's scope, since
     * "ביטול" is still shown after the page was left. Undispatched, so that each takes its turn at the lock right here:
     * dispatched ones reach it in any order, and a correction by voice took the item that was said after it.
     */
    private fun change(block: suspend () -> Unit) {
        graph.appScope.launch(start = CoroutineStart.UNDISPATCHED) { changing.withLock { block() } }
    }

    private val changing = Mutex()
}
