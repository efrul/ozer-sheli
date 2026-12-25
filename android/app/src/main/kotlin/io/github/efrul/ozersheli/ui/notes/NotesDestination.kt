package io.github.efrul.ozersheli.ui.notes

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.speechInput
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.Messages

/**
 * The notes and the lists in the app: their view model, the search by voice, and what is said after a change, with
 * "ביטול". It opens on [home], all of them or the lists; with [create] it asks at once for the name of a new list.
 * [onOpenList] opens a list, to add to it when the second is true.
 */
@Composable
fun NotesDestination(
    graph: AppGraph,
    onOpen: (Note) -> Unit,
    onNew: () -> Unit,
    onOpenList: (Long, Boolean) -> Unit,
    onBack: () -> Unit,
    home: NotesFilter = NotesFilter.All,
    create: Boolean = false,
) {
    val vm = viewModel { NotesViewModel(graph, home) }
    val state by vm.state.collectAsStateWithLifecycle()
    val labels by vm.allLabels.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val voice = remember { VoiceSearch(graph.speechInput(context), onText = vm::setQuery) }
    DisposableEffect(voice) { onDispose { voice.release() } }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) voice.listen() else voice.denied()
    }
    val messages = LocalMessages.current
    val resources = LocalResources.current
    NotesScreen(
        state = state,
        onQueryChange = vm::setQuery,
        onOpen = onOpen,
        onNew = onNew,
        onBack = onBack,
        onOpenList = onOpenList,
        onNewList = { name -> vm.newList(name) { onOpenList(it, true) } },
        startCreating = create,
        home = home,
        actions = remember(vm, messages, resources) { UndoableNotesActions(vm, messages, resources) },
        allLabels = labels,
        onFilter = vm::setFilter,
        onToggleLayout = { vm.setAsList(!state.asList) },
        listening = voice.listening,
        onStopListening = voice::cancel,
        onMic = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (voice.listening || granted) voice.toggle() else mic.launch(Manifest.permission.RECORD_AUDIO)
        },
        voiceError = voice.error,
        onVoiceErrorShown = voice::errorShown,
    )
}

/** Each change is done at once, and what it did is said with a "ביטול" beside it, as in the lists. */
private class UndoableNotesActions(
    private val vm: NotesViewModel,
    private val messages: Messages?,
    private val resources: Resources,
) : NotesActions {
    override fun pin(notes: List<Note>, pinned: Boolean) = vm.setPinned(notes, pinned)

    override fun color(notes: List<Note>, color: String?) {
        vm.setColor(notes, color)
        undoable(R.plurals.notes_colored, notes) { vm.putBack(notes) }
    }

    override fun label(notes: List<Note>, label: String, on: Boolean) = vm.setLabel(notes, label, on)

    override fun changeLabel(from: String, to: String?) = vm.changeLabel(from, to)

    override fun archive(notes: List<Note>, on: Boolean) {
        vm.archive(notes, on)
        undoable(if (on) R.plurals.notes_archived else R.plurals.notes_unarchived, notes) { vm.putBack(notes) }
    }

    override fun delete(notes: List<Note>) {
        vm.throwOut(notes)
        undoable(R.plurals.notes_thrown_out, notes, vm::takeBack)
    }

    override fun takeOut(notes: List<Note>) {
        vm.takeOut(notes)
        undoable(R.plurals.notes_taken_out, notes) { vm.putBack(notes) }
    }

    override fun deleteForever(notes: List<Note>) = vm.deleteForever(notes)

    override fun emptyTrash() = vm.emptyTrash()

    override fun pinLists(lists: List<TaskList>, pinned: Boolean) = vm.setListsPinned(lists, pinned)

    override fun deleteLists(lists: List<TaskList>) = vm.deleteLists(lists)

    /** What is checked in a list's card leaves it, so it can be put back too. */
    override fun check(item: ListItem) {
        vm.check(item, done = true)
        checked(item.text) { vm.check(item, done = false) }
    }

    override fun check(row: NoteItem, done: Boolean) {
        vm.check(row, done)
        if (done) checked(row.text) { vm.check(row, done = false) }
    }

    private fun checked(text: String, onUndo: () -> Unit) = messages?.show(
        resources.getString(R.string.list_item_checked, text),
        resources.getString(R.string.action_undo),
        onUndo,
    )

    private fun undoable(said: Int, notes: List<Note>, onUndo: () -> Unit) {
        val text = resources.getQuantityString(said, notes.size, notes.size)
        messages?.show(text, resources.getString(R.string.action_undo), onUndo)
    }
}
