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
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.Messages

/** The notes in the app: their view model, the search by voice, and what is said after a change, with "ביטול". */
@Composable
fun NotesDestination(graph: AppGraph, onOpen: (Note) -> Unit, onNew: () -> Unit, onBack: () -> Unit) {
    val vm = viewModel { NotesViewModel(graph) }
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

    private fun undoable(said: Int, notes: List<Note>, onUndo: () -> Unit) {
        val text = resources.getQuantityString(said, notes.size, notes.size)
        messages?.show(text, resources.getString(R.string.action_undo), onUndo)
    }
}
