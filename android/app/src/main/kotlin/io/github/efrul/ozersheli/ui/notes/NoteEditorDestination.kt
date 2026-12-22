package io.github.efrul.ozersheli.ui.notes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.ui.common.rememberDictation
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import java.time.LocalDateTime

/** The note editor in the app: its view model, dictation and back. */
@Composable
fun NoteEditorDestination(graph: AppGraph, noteId: Long, onBack: () -> Unit) {
    val vm = viewModel { NoteEditorViewModel(graph, noteId) }
    val draft by vm.draft.collectAsStateWithLifecycle()
    val labels by vm.allLabels.collectAsStateWithLifecycle()
    val dictation = rememberDictation { text ->
        if (vm.draft.value.checklist) vm.addItem(text) else vm.append(text)
    }
    val actions = remember(vm) {
        object : NoteEditorActions {
            override fun change(transform: (NoteDraft) -> NoteDraft) = vm.update(transform)

            override fun setChecklist(on: Boolean) = vm.setChecklist(on)

            override fun addItem(text: String) = vm.addItem(text)

            override fun updateItem(item: NoteItem) = vm.updateItem(item)

            override fun deleteItem(item: NoteItem) = vm.deleteItem(item)

            override fun addLabel(label: String) = vm.addLabel(label)

            override fun removeLabel(label: String) = vm.removeLabel(label)

            override fun setReminder(draft: ReminderDraft) = vm.setReminder(draft)

            override fun removeReminder() = vm.removeReminder()

            override fun dictate() = dictation.toggle()

            override fun delete() = vm.delete(onBack)

            override fun save() = vm.saveNow()

            override fun back() = onBack()
        }
    }
    NoteEditorScreen(
        draft = draft,
        actions = actions,
        now = LocalDateTime.now(graph.clock),
        zone = graph.clock.zone,
        labelsInUse = labels,
        listening = dictation.state.listening,
        heard = dictation.state.heard,
        canDictate = dictation.state.available,
    )
}
