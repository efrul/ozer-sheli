package io.github.efrul.ozersheli.ui.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import io.github.efrul.ozersheli.ui.common.rememberLongDictation

/**
 * The page of the list [id]; [focusAdd] opens the keyboard to add to it, and [dictate] listens for what to add. A list
 * that is gone, such as one that an icon still opens, leads to all of them ([onGone]), and one that is deleted while it
 * is open goes [onBack].
 */
@Composable
fun ListDestination(
    graph: AppGraph,
    id: Long,
    onBack: () -> Unit,
    onGone: () -> Unit,
    focusAdd: Boolean = false,
    dictate: Boolean = false,
) {
    val vm = viewModel { ListViewModel(graph, id, focusAdd) }
    val state by vm.state.collectAsStateWithLifecycle()
    var seen by rememberSaveable { mutableStateOf(false) }
    val gone = !state.loading && state.current == null
    LaunchedEffect(gone, state.current != null) {
        if (state.current != null) seen = true
        if (gone) if (seen) onBack() else onGone()
    }
    val dictation = rememberLongDictation(rows = true, vm::dictated)
    DictateAtOnce(dictation, dictate, ready = state.current != null)
    val context = LocalContext.current
    val messages = LocalMessages.current
    val sorry = stringResource(R.string.phone_icons_failed)
    val actions = remember(vm, onBack, context, messages, sorry) {
        ListActions(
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
    ListScreen(state, actions, dictation = dictation)
}
