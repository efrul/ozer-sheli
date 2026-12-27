@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.platform.HebrewDates
import java.time.LocalTime

/**
 * Asks for a time on Material's clock, starting from [time]. [title] says which one where more than one is asked for, and
 * [clear] is a button in place of "ביטול" ("בלי סיום").
 */
@Composable
fun TimeDialog(
    time: LocalTime,
    onTime: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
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
        title = title?.let { { Text(it, style = MaterialTheme.typography.titleLarge) } },
        text = { TimePicker(state, Modifier.verticalScroll(rememberScrollState())) },
    )
}

/**
 * Asks for the hours of something as one question: until when comes right after from when. [start] is false to change
 * only the end. [clear] is a button of the end in place of "ביטול", for something that may have none.
 */
@Composable
fun HoursDialog(
    start: Boolean,
    from: LocalTime,
    to: LocalTime,
    onFrom: (LocalTime) -> Unit,
    onTo: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
    clear: String? = null,
    onClear: () -> Unit = onDismiss,
) {
    var ending by rememberSaveable { mutableStateOf(!start) }
    key(ending) {
        if (ending) {
            TimeDialog(
                time = to,
                onTime = onTo,
                onDismiss = onDismiss,
                title = stringResource(R.string.hours_end_title, HebrewDates.time(from)),
                clear = clear,
                onClear = onClear,
            )
        } else {
            TimeDialog(
                time = from,
                onTime = {
                    ending = true
                    onFrom(it)
                },
                onDismiss = onDismiss,
                title = stringResource(R.string.hours_start_title),
            )
        }
    }
}
