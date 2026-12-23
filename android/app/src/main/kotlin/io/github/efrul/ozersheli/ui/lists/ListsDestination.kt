package io.github.efrul.ozersheli.ui.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.ui.common.rememberDictation

/** The lists screen, on the list [start] when it was opened for one; [focusAdd] opens the keyboard to add to it. */
@Composable
fun ListsDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    start: Long? = null,
    focusAdd: Boolean = false,
    create: Boolean = false,
) {
    val vm = viewModel { ListsViewModel(graph, start, focusAdd) }
    val state by vm.state.collectAsStateWithLifecycle()
    val actions = remember(vm, onBack) {
        ListsActions(
            onShowAsCards = vm::showAsCards,
            onSelect = vm::select,
            onOpenCard = vm::openFromCard,
            onBackToCards = vm::backToCards,
            onCreate = vm::create,
            onAdd = vm::add,
            onAddShown = vm::addShown,
            onToggle = vm::toggle,
            onCheck = vm::check,
            onRemove = vm::remove,
            onRestore = vm::restore,
            onStep = vm::step,
            onSave = vm::save,
            onMove = vm::move,
            onMoveToNew = vm::moveToNew,
            onPutBack = vm::putBack,
            onReorder = vm::reorder,
            onRename = vm::rename,
            onPin = vm::setPinned,
            onDelete = vm::delete,
            onBack = onBack,
        )
    }
    ListsScreen(state, actions, dictation = rememberDictation(vm::addSpoken), startCreating = create)
}
