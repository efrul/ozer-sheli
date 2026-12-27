package io.github.efrul.ozersheli.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.backup.Backup
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.settings.SettingRow
import java.time.LocalDate
import java.time.ZoneId

/** What the rows of the backup do; null [onUndo] while there is no restore to take back. */
@Immutable
data class BackupActions(val onSave: () -> Unit = {}, val onRestore: () -> Unit = {}, val onUndo: (() -> Unit)? = null)

/** "גיבוי" on the page of the app itself (docs/design/screens.md §12). */
@Composable
internal fun BackupRows(actions: BackupActions) {
    GroupTitle(stringResource(R.string.backup_title))
    RowGroup {
        SettingRow(stringResource(R.string.backup_save), stringResource(R.string.backup_save_body), actions.onSave)
        SettingRow(
            stringResource(R.string.backup_restore),
            stringResource(R.string.backup_restore_body),
            actions.onRestore,
        )
        actions.onUndo?.let { undo ->
            SettingRow(stringResource(R.string.backup_undo), stringResource(R.string.backup_undo_body), undo)
        }
    }
}

/** The files, the question before a restore, and what is said after each. */
@Composable
internal fun rememberBackupActions(graph: AppGraph): BackupActions {
    val context = LocalContext.current
    val resources = LocalResources.current
    val messages = LocalMessages.current
    val vm = viewModel { BackupViewModel(graph) }
    val canUndo by graph.backups.canUndo.collectAsStateWithLifecycle()
    val asking by vm.asking.collectAsStateWithLifecycle()
    val say = { said: Int -> messages?.show(resources.getString(said)) ?: Unit }
    val undo = { vm.undo(say) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(JSON)) { file ->
        if (file != null) vm.save(context.contentResolver, file, say)
    }
    // A file that was sent in a chat may come back with another type, and what is inside it is what counts.
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) vm.open(context.contentResolver, file, say)
    }
    asking?.let { backup ->
        RestoreDialog(
            backup = backup,
            zone = graph.clock.zone,
            onRestore = {
                vm.restore(backup) { said ->
                    if (said == R.string.backup_restored) {
                        messages?.show(resources.getString(said), resources.getString(R.string.action_undo), undo)
                    } else {
                        say(said)
                    }
                }
            },
            onDismiss = vm::dismiss,
        )
    }
    return BackupActions(
        onSave = { save.launch("ozer-backup-${LocalDate.now(graph.clock)}.json") },
        onRestore = { open.launch(arrayOf("*/*")) },
        onUndo = undo.takeIf { canUndo },
    )
}

/** Before a restore: when [backup] is from and what it has, and that it comes in place of what is here. */
@Composable
internal fun RestoreDialog(backup: Backup, zone: ZoneId, onRestore: () -> Unit, onDismiss: () -> Unit) {
    val day = backup.madeAt?.atZone(zone)
    val has = listOf(
        backup.notes to R.plurals.backup_notes,
        backup.lists to R.plurals.backup_lists,
        backup.reminders to R.plurals.backup_reminders,
        backup.events to R.plurals.backup_events,
        backup.automations to R.plurals.backup_automations,
    ).filter { (count, _) -> count > 0 }.map { (count, name) -> pluralStringResource(name, count, count) }
    val what = if (has.isEmpty()) stringResource(R.string.backup_has_settings) else has.joinToString(", ")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (day == null) {
                    stringResource(R.string.backup_ask)
                } else {
                    val time = HebrewDates.time(day.toLocalTime())
                    stringResource(R.string.backup_ask_of, HebrewDates.dayMonth(day.toLocalDate()), time)
                },
            )
        },
        text = { Text(stringResource(R.string.backup_ask_body, what)) },
        confirmButton = { TextButton(onClick = onRestore) { Text(stringResource(R.string.backup_ask_restore)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private const val JSON = "application/json"
