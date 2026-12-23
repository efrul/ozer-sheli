package io.github.efrul.ozersheli.ui.notes

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.designsystem.component.rowColors
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.AddRow
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons
import io.github.efrul.ozersheli.ui.common.typingArea

/**
 * The labels of a note, or of several notes: a tap puts one on or takes it off ([state] is indeterminate for one that
 * only some of the notes have), and the first row makes a new one. The pencil at the end of a label opens its name, to
 * change it, or to delete the label ([onChange] without a name), in every note that has it.
 */
@Composable
internal fun LabelPanel(
    labels: List<String>,
    state: (String) -> ToggleableState,
    onLabel: (label: String, on: Boolean) -> Unit,
    onChange: (from: String, to: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    fun change(to: String?) {
        editing?.takeIf { it != to }?.let { onChange(it, to) }
        editing = null
    }
    val buttons: @Composable ColumnScope.() -> Unit = {
        PanelButtons(
            confirm = stringResource(R.string.action_save),
            dismiss = stringResource(R.string.note_label_delete),
            onConfirm = { change(name.trim()) },
            onDismiss = { change(null) },
            enabled = name.isNotBlank(),
        )
    }
    Panel(
        onDismiss = onDismiss,
        title = stringResource(if (editing == null) R.string.note_labels else R.string.note_label_edit_title),
        full = true,
        onBack = { editing = null }.takeIf { editing != null },
        footer = buttons.takeIf { editing != null },
    ) {
        if (editing == null) {
            Labels(
                labels = labels,
                state = state,
                onLabel = onLabel,
                onEdit = {
                    editing = it
                    name = it
                },
                // A name that was typed is a label also when the keyboard was closed on it.
                modifier = Modifier.typingArea(),
            )
        } else {
            TitleField(
                value = name,
                label = stringResource(R.string.note_label_name),
                onChange = { name = it.take(LABEL_MAX) },
                modifier = Modifier.typingArea(),
            )
            Text(
                text = stringResource(R.string.note_label_edit_about),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun Labels(
    labels: List<String>,
    state: (String) -> ToggleableState,
    onLabel: (String, Boolean) -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
) = RowGroup(modifier) {
    AddRow(
        container = rowColors(RowTone.PLAIN).first,
        focus = remember { FocusRequester() },
        onAdd = { onLabel(it.trim().take(LABEL_MAX), true) },
        hint = stringResource(R.string.note_label_new),
    )
    labels.forEach { label ->
        val on = state(label)
        GroupRow(
            title = label,
            leading = { TriStateCheckbox(state = on, onClick = null) },
            trailing = {
                ActionIcon(OzerIcons.Edit, stringResource(R.string.note_label_edit, label), { onEdit(label) })
            },
            onClick = { onLabel(label, on != ToggleableState.On) },
            modifier = Modifier.semantics { toggleableState = on },
        )
    }
}

/** Whether all of several notes have a [label], some of them, or none; [labels] are those of each note. */
internal fun stateOf(label: String, labels: List<List<String>>): ToggleableState = when (labels.count { label in it }) {
    0 -> ToggleableState.Off
    labels.size -> ToggleableState.On
    else -> ToggleableState.Indeterminate
}

private const val LABEL_MAX = 30
