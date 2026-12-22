@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import java.time.LocalTime

/** Asks for a time on Material's clock, starting from [time]; [clear] is a button in place of "ביטול" ("בלי סיום"). */
@Composable
fun TimeDialog(
    time: LocalTime,
    onTime: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
    clear: String? = null,
    onClear: () -> Unit = onDismiss,
) {
    val state = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onTime(LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = if (clear == null) onDismiss else onClear) {
                Text(clear ?: stringResource(R.string.action_cancel))
            }
        },
        text = { TimePicker(state) },
    )
}
