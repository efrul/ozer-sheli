package io.github.efrul.ozersheli.ui.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.surfaces.DictationPlace
import io.github.efrul.ozersheli.surfaces.DictationShortcuts
import io.github.efrul.ozersheli.ui.common.DictateAtOnce
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.rememberDictation

/**
 * The lists screen, on the list [start] when it was opened for one; [focusAdd] opens the keyboard to add to it, and
 * [dictate] listens for what to add.
 */
@Composable
fun ListsDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    start: Long? = null,
    focusAdd: Boolean = false,
    dictate: Boolean = false,
    create: Boolean = false,
) {
    val vm = viewModel { ListsViewModel(graph, start, focusAdd) }
    val state by vm.state.collectAsStateWithLifecycle()
    val dictation = rememberDictation(vm::addSpoken)
    // Into that list, and not into the one that is shown when it is gone.
    DictateAtOnce(dictation, dictate, ready = !state.loading && state.current?.list?.id == start)
    val context = LocalContext.current
    val messages = LocalMessages.current
    val sorry = stringResource(R.string.phone_icons_failed)
    val actions = remember(vm, onBack, context, messages, sorry) {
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
            onDictationIcon = { list ->
                if (!DictationShortcuts.pin(context, DictationPlace.of(list))) messages?.show(sorry)
            },
            onDelete = vm::delete,
            onBack = onBack,
        )
    }
    ListsScreen(state, actions, dictation = dictation, startCreating = create)
}
