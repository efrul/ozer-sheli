package io.github.efrul.ozersheli.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R

/**
 * Asks how high the place of the zmanim is, in meters above the sea: a city is on more than one hill, and Haifa is both
 * at the sea and on the Carmel. It starts from [meters], the height in use. [known] is the one that the app has for the
 * city, and writing it, or an empty field, goes back to it (null).
 */
@Composable
internal fun HeightDialog(meters: Int, known: Int, onMeters: (Int?) -> Unit, onDismiss: () -> Unit) {
    var number by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val text = meters.coerceAtLeast(0).toString()
        mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
    }
    val typed = number.text.toIntOrNull()
    val tooHigh = typed != null && typed > MOST_METERS
    val done = { onMeters(typed.takeIf { it != known.coerceAtLeast(0) }) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_zmanim_height)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = number,
                    onValueChange = { new ->
                        number = new.copy(text = new.text.filter(Char::isDigit).take(MOST_DIGITS))
                    },
                    label = { Text(stringResource(R.string.settings_zmanim_height_label)) },
                    supportingText = {
                        Text(
                            if (tooHigh) {
                                stringResource(R.string.settings_zmanim_height_most, MOST_METERS)
                            } else {
                                stringResource(R.string.settings_zmanim_height_known, known.coerceAtLeast(0))
                            },
                        )
                    },
                    isError = tooHigh,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (!tooHigh) done() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                )
                Text(
                    stringResource(R.string.settings_zmanim_height_rest),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = done, enabled = !tooHigh) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Higher than any town that people live in and see the sun set from below it. */
private const val MOST_METERS = 3000
private const val MOST_DIGITS = 4
