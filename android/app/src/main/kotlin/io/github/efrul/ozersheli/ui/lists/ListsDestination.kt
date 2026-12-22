package io.github.efrul.ozersheli.ui.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.ui.common.AddBarEvent
import io.github.efrul.ozersheli.ui.common.rememberAddBar

/** The lists screen, on the list [start] when it was opened for one; [focusAdd] opens the keyboard to add to it. */
@Composable
fun ListsDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    start: Long? = null,
    focusAdd: Boolean = false,
    create: Boolean = false,
) {
    val vm = viewModel { ListsViewModel(graph, start) }
    val state by vm.state.collectAsStateWithLifecycle()
    val add = rememberAddBar(graph, onTyped = vm::add, onSpoken = vm::addSpoken, focus = focusAdd)
    val actions = remember(vm, add, onBack) {
        ListsActions(
            onShowAsCards = vm::showAsCards,
            onSelect = vm::select,
            onOpenCard = vm::openFromCard,
            onBackToCards = vm::backToCards,
            onCreate = {
                vm.create(it)
                // A new list is empty, so what comes next is an item.
                add.onEvent(AddBarEvent.Field)
            },
            onToggle = vm::toggle,
            onRemove = vm::remove,
            onRestore = vm::restore,
            onReorder = vm::reorder,
            onClearDone = vm::clearDone,
            onRename = vm::rename,
            onPin = vm::setPinned,
            onDelete = vm::delete,
            onBack = onBack,
        )
    }
    ListsScreen(
        state = state,
        actions = actions,
        add = add.controller.ui,
        onAddEvent = add.onEvent,
        level = { add.controller.level },
        startCreating = create,
    )
}
