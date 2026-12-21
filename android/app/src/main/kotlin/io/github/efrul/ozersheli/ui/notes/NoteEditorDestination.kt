package io.github.efrul.ozersheli.ui.notes

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.speechInput
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import java.time.LocalDateTime

/** The note editor in the app: its view model, dictation with the microphone permission, and back. */
@Composable
fun NoteEditorDestination(graph: AppGraph, noteId: Long, onBack: () -> Unit) {
    val vm = viewModel { NoteEditorViewModel(graph, noteId) }
    val draft by vm.draft.collectAsStateWithLifecycle()
    val labels by vm.allLabels.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dictation = remember {
        Dictation(graph.speechInput(context)) { text ->
            if (vm.draft.value.checklist) vm.addItem(text) else vm.append(text)
        }
    }
    DisposableEffect(dictation) { onDispose { dictation.release() } }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) dictation.listen() else dictation.denied()
    }
    LaunchedEffect(dictation.error) {
        dictation.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            dictation.errorShown()
        }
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

            override fun setReminder(text: String, at: LocalDateTime, repeat: ReminderRepeat) =
                vm.setReminder(text, at, repeat)

            override fun removeReminder() = vm.removeReminder()

            override fun dictate() {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                if (dictation.listening || granted) dictation.toggle() else mic.launch(Manifest.permission.RECORD_AUDIO)
            }

            override fun delete() = vm.delete(onBack)

            override fun back() = onBack()
        }
    }
    NoteEditorScreen(
        draft = draft,
        actions = actions,
        now = LocalDateTime.now(graph.clock),
        zone = graph.clock.zone,
        labelsInUse = labels,
        listening = dictation.listening,
        heard = dictation.heard,
        canDictate = dictation.available,
    )
}
