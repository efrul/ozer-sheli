package io.github.efrul.ozersheli.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.platform.HeadsetAnswer
import io.github.efrul.ozersheli.platform.HeadsetPress

/** "כפתור האוזניות" in one line: what it does, or who answers each kind when they differ. */
@Composable
internal fun headsetSummary(answers: Map<HeadsetPress, HeadsetAnswer>): String =
    when (val same = answers.values.distinct().singleOrNull()) {
        HeadsetAnswer.Ours -> stringResource(R.string.settings_headset_ours)

        HeadsetAnswer.Asks -> stringResource(R.string.settings_headset_asks)

        is HeadsetAnswer.Other -> stringResource(R.string.settings_headset_other, same.label)

        null -> answers.map { (press, answer) ->
            stringResource(R.string.settings_headset_kind, stringResource(press.label), answer.who())
        }.joinToString(" · ")
    }

/** Who answers each kind of headset, and how to make it this app (docs/platform/assistant.md §3.1). */
@Composable
internal fun HeadsetDialog(
    answers: Map<HeadsetPress, HeadsetAnswer>,
    onChoose: (HeadsetPress) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_headset)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (HeadsetAnswer.Asks in answers.values) Text(stringResource(R.string.settings_headset_how))
                if (answers.values.any { it is HeadsetAnswer.Other }) {
                    Text(stringResource(R.string.settings_headset_how_other))
                }
                answers.forEach { (press, answer) -> HeadsetRow(press, answer, onChoose = { onChoose(press) }) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun HeadsetRow(press: HeadsetPress, answer: HeadsetAnswer, onChoose: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(
                stringResource(press.label),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(answer.who(), style = MaterialTheme.typography.bodyMedium)
        }
        if (answer != HeadsetAnswer.Ours) {
            val action =
                if (answer == HeadsetAnswer.Asks) R.string.settings_headset_choose else R.string.settings_default_change
            TextButton(onClick = onChoose) { Text(stringResource(action)) }
        }
    }
}

@get:StringRes
private val HeadsetPress.label: Int
    get() = when (this) {
        HeadsetPress.BLUETOOTH -> R.string.settings_headset_bluetooth
        HeadsetPress.WIRED -> R.string.settings_headset_wired
    }

@Composable
private fun HeadsetAnswer.who(): String = when (this) {
    HeadsetAnswer.Ours -> stringResource(R.string.app_name)
    HeadsetAnswer.Asks -> stringResource(R.string.settings_headset_none)
    is HeadsetAnswer.Other -> label
}
