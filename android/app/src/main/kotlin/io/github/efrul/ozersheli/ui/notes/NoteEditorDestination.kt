package io.github.efrul.ozersheli.ui.notes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.surfaces.DictationPlace
import io.github.efrul.ozersheli.surfaces.DictationShortcuts
import io.github.efrul.ozersheli.ui.common.DictateAtOnce
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.rememberLongDictation
import io.github.efrul.ozersheli.ui.common.shareText
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * The page of a note or a list in the app: its view model, dictation and back. A note that is put away or thrown out
 * closes it, and the screen under it says so, with "ביטול". [onOpen] opens another note, a copy that was made of this
 * one. With [add] the keyboard is open to add to the list, and with [dictate] it listens at once. When [onGone] is given,
 * a note that is not there any more, such as a list that an icon still opens, leads there and not to a new note.
 */
@Composable
fun NoteEditorDestination(
    graph: AppGraph,
    noteId: Long,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    add: Boolean = false,
    dictate: Boolean = false,
    onGone: (() -> Unit)? = null,
) {
    val vm = viewModel { NoteEditorViewModel(graph, noteId) }
    val draft by vm.draft.collectAsStateWithLifecycle()
    val labels by vm.allLabels.collectAsStateWithLifecycle()
    val lists by vm.otherLists.collectAsStateWithLifecycle()
    val dictation = rememberLongDictation(rows = draft.checklist, vm::dictated)
    DictateAtOnce(dictation, dictate, ready = draft.loaded && !draft.trashed)
    val messages = LocalMessages.current
    val resources = LocalResources.current
    val context = LocalContext.current
    val leave by rememberUpdatedState(onBack)
    val open by rememberUpdatedState(onOpen)
    val gone by rememberUpdatedState(onGone ?: onBack)
    val missing = draft.loaded && draft.id == 0L && noteId != 0L && onGone != null
    LaunchedEffect(missing, draft.gone) {
        if (missing) {
            gone()
        } else if (draft.gone) {
            leave()
        }
    }
    val actions = remember(vm, messages, resources, context) {
        object : NoteEditorActions {
            override fun change(transform: (NoteDraft) -> NoteDraft) = vm.update(transform)

            override fun changeRows(
                said: String,
                back: (NoteDraft) -> NoteDraft,
                transform: (NoteDraft) -> NoteDraft,
            ) {
                vm.update(transform)
                undoable(said) { vm.takeBack(back) }
            }

            override fun move(ids: Set<Long>, to: ListSummary) = moved(to.name, ids) { to.id }

            override fun moveToNew(ids: Set<Long>, name: String) {
                if (name.isNotBlank()) moved(name, ids) { graph.lists.named(name).id }
            }

            private fun moved(name: String, ids: Set<Long>, to: suspend () -> Long) = vm.move(ids, to) { back ->
                undoable(resources.getString(R.string.list_moved, name)) { graph.appScope.launch { back() } }
            }

            override fun undo(writing: Boolean) = vm.undo(writing)

            override fun redo(writing: Boolean) = vm.redo(writing)

            override fun setLabel(label: String, on: Boolean) = vm.setLabel(label, on)

            override fun changeLabel(from: String, to: String?) = vm.changeLabel(from, to)

            override fun setReminder(draft: ReminderDraft) = vm.setReminder(draft)

            override fun removeReminder() = vm.removeReminder()

            override fun dictate() = dictation.toggle()

            override fun share() = context.shareText(vm.draft.value.asText())

            override fun copy() = vm.copy { copy ->
                messages?.show(
                    text = resources.getString(R.string.note_copied),
                    action = resources.getString(R.string.note_copy_open),
                    onAction = { open(copy) },
                )
            }

            override fun dictationIcon() {
                val note = vm.draft.value
                val place = DictationPlace.of(
                    note.id,
                    note.title,
                    note.body,
                    note.items.map {
                        it.text
                    },
                    note.checklist,
                )
                if (!DictationShortcuts.pin(context, place)) {
                    messages?.show(resources.getString(R.string.phone_icons_failed))
                }
            }

            override fun archive(on: Boolean) = vm.archive(on) { before ->
                if (on) leave()
                undoable(one(if (on) R.plurals.notes_archived else R.plurals.notes_unarchived)) {
                    graph.appScope.launch { graph.notes.putBack(listOf(before)) }
                }
            }

            override fun delete() = vm.delete { thrown ->
                leave()
                if (thrown != null) {
                    undoable(one(R.plurals.notes_thrown_out)) {
                        graph.appScope.launch { graph.noteTrash.takeBack(thrown) }
                    }
                }
            }

            override fun takeOut() {
                vm.takeOut()
                messages?.show(one(R.plurals.notes_taken_out))
            }

            override fun deleteForever() = vm.deleteForever { leave() }

            override fun save() = vm.saveNow()

            override fun back() {
                dictation.state.keep()
                leave()
            }

            private fun one(said: Int) = resources.getQuantityString(said, 1, 1)

            private fun undoable(said: String, onUndo: () -> Unit) {
                messages?.show(said, resources.getString(R.string.action_undo), onUndo)
            }
        }
    }
    NoteEditorScreen(
        draft = draft,
        actions = actions,
        now = LocalDateTime.now(graph.clock),
        zone = graph.clock.zone,
        labelsInUse = labels,
        otherLists = lists,
        adding = add,
        heard = dictation.state.heard.takeIf { dictation.state.listening },
        level = { dictation.state.level },
        goesOn = dictation.state.goesOn,
        canDictate = dictation.state.available,
    )
}
