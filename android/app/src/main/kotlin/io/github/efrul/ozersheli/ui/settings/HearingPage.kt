package io.github.efrul.ozersheli.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.nlu.HeardWords

/**
 * "תיקוני שמיעה" (docs/design/screens.md §12): each word that is heard wrong, by what was meant, and a row that adds one.
 * [onFix] opens a fix, or a new one for null.
 */
@Composable
internal fun HearingPage(fixes: List<HeardFix>, onFix: (HeardFix?) -> Unit) {
    RowGroup {
        GroupRow(
            title = stringResource(R.string.hearing_what),
            detail = stringResource(R.string.hearing_what_body),
        )
        for (fix in fixes) {
            GroupRow(
                title = fix.meant,
                detail = stringResource(R.string.hearing_heard_as, fix.heard),
                trailingIcon = OzerIcons.Forward,
                onClick = { onFix(fix) },
            )
        }
        GroupRow(
            title = stringResource(R.string.hearing_add),
            plainIcon = OzerIcons.Add,
            tone = RowTone.ACTION,
            onClick = { onFix(null) },
        )
    }
}

/** Writes a fix: a new one, or [fix] to change or to delete. A fix for what is heard as before takes its place. */
@Composable
internal fun HearingDialog(fix: HeardFix?, onSave: (HeardFix) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var heard by rememberSaveable { mutableStateOf(fix?.heard.orEmpty()) }
    var meant by rememberSaveable { mutableStateOf(fix?.meant.orEmpty()) }
    val written = HeardFix(heard.trim(), meant.trim())
    val good = HeardWords.isFix(written)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (fix == null) runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (fix == null) R.string.hearing_add else R.string.hearing_one)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = meant,
                    onValueChange = { meant = it.take(LONGEST) },
                    label = { Text(stringResource(R.string.hearing_meant)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                )
                OutlinedTextField(
                    value = heard,
                    onValueChange = { heard = it.take(LONGEST) },
                    label = { Text(stringResource(R.string.hearing_heard)) },
                    supportingText = { Text(stringResource(R.string.hearing_heard_help)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (good) onSave(written) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(written) }, enabled = good) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (fix != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

private const val LONGEST = 60
