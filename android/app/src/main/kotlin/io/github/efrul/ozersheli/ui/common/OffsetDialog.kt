package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.engine.HebrewText
import kotlin.math.abs

/**
 * How far from a time something comes: "חצי שעה לפני", "10 דקות אחרי", or "בזמן עצמו". [before] is in seconds, and
 * negative for after the time.
 */
@Composable
fun offsetText(before: Int): String = when {
    before == 0 -> stringResource(R.string.offset_none)
    before > 0 -> stringResource(R.string.offset_before, HebrewText.duration(before.toLong()))
    else -> stringResource(R.string.offset_after, HebrewText.duration(-before.toLong()))
}

/** What [OffsetDialog] says of the time on it: when that is, or why it cannot be. */
data class OffsetNote(val text: String, val possible: Boolean = true)

/**
 * Asks for any time before or after another one, for whoever the ready choices do not suit: a number, minutes or hours,
 * before or after, as a calendar app asks for a notification. It starts from [before], in minutes (negative for after),
 * and answers with the same; [note] is said under it. Why a number is too big is said right under the number, where the
 * keyboard of a small phone does not cover it. With [onlyAfter] or [onlyBefore] there is no side to choose.
 */
@Composable
fun OffsetDialog(
    before: Int,
    onBefore: (Int) -> Unit,
    onDismiss: () -> Unit,
    onlyAfter: Boolean = false,
    onlyBefore: Boolean = false,
    note: (before: Int) -> OffsetNote? = { null },
) {
    val start = abs(before).takeIf { it > 0 } ?: START_MINUTES
    // An hour is 60 minutes here, so that 50 or 70 of them are only typed.
    var hours by rememberSaveable { mutableStateOf(start > HOUR && start % HOUR == 0) }
    var number by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val text = (if (hours) start / HOUR else start).toString()
        mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
    }
    var after by rememberSaveable { mutableStateOf(onlyAfter || (before < 0 && !onlyBefore)) }
    val minutes = (number.text.toIntOrNull() ?: 0) * if (hours) HOUR else 1
    val chosen = if (after) -minutes else minutes
    val tooFar = minutes > MOST_MINUTES
    val said = if (minutes > 0 && !tooFar) note(chosen) else null
    val valid = minutes > 0 && !tooFar && said?.possible != false
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.offset_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val track = MaterialTheme.colorScheme.surfaceContainerHighest
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val amount = stringResource(R.string.offset_amount)
                    val problem = stringResource(R.string.offset_too_far)
                    OutlinedTextField(
                        value = number,
                        onValueChange = { new ->
                            number = new.copy(text = new.text.filter(Char::isDigit).take(MOST_DIGITS))
                        },
                        textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                        singleLine = true,
                        isError = tooFar,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { if (valid) onBefore(chosen) }),
                        modifier = Modifier
                            .width(92.dp)
                            .focusRequester(focus)
                            .semantics {
                                contentDescription = amount
                                if (tooFar) error(problem)
                            },
                    )
                    SideChoice(listOf(false, true), hours, { hours = it }, Modifier.weight(1f), track) {
                        stringResource(if (it) R.string.offset_hours else R.string.offset_minutes)
                    }
                }
                if (tooFar) {
                    Text(
                        stringResource(R.string.offset_too_far),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!onlyAfter && !onlyBefore) {
                    SideChoice(listOf(false, true), after, { after = it }, Modifier.fillMaxWidth(), track) {
                        stringResource(if (it) R.string.offset_side_after else R.string.offset_side_before)
                    }
                }
                if (said != null) {
                    Text(
                        said.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.run { if (said.possible) onSurfaceVariant else error },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onBefore(chosen) }, enabled = valid) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private const val HOUR = 60

/** What the dialog opens on when nothing was chosen before it. */
private const val START_MINUTES = 45

/** Up to a day away. */
private const val MOST_MINUTES = 24 * HOUR
private const val MOST_DIGITS = 4
