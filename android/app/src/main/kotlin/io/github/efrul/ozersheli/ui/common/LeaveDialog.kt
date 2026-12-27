package io.github.efrul.ozersheli.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R

/**
 * Leaving an editor with changes that were not saved: save them, leave without them, or stay ([onDismiss]). [canSave] is
 * false while what was written can't be saved as it is, such as a reminder at a time that passed.
 */
@Composable
internal fun LeaveDialog(
    title: String,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
    canSave: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(stringResource(R.string.leave_body)) },
        confirmButton = {
            TextButton(onClick = onSave, enabled = canSave) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.leave_discard)) } },
    )
}
