package io.github.efrul.ozersheli.ui.actions

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.ConnectedChoice
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SectionTitle
import java.time.LocalTime

/** What the editor does with its buttons. */
data class ActionEditActions(
    val onName: (String) -> Unit = {},
    val onChoose: (Action) -> Unit = {},
    val onRequest: (String) -> Unit = {},
    val onSwitchMode: (Boolean?) -> Unit = {},
    val onInQuick: (Boolean) -> Unit = {},
    val onInTile: (Boolean) -> Unit = {},
    val onInShortcut: (Boolean) -> Unit = {},
    val onShowWhen: (ShowWhen) -> Unit = {},
    val onTry: () -> Unit = {},
    val onTried: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/**
 * The editor of a personal action (U17, docs/design/screens.md §17, sketch `action-edit`): what happens, with
 * "ניסיון" that runs it without saving; its name; and where it is shown. "מתי להציג", the other places and a name
 * that is also a request come next (U17, U45).
 */
@Composable
fun ActionEditScreen(draft: ActionDraft, actions: ActionEditActions) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(draft.tried) {
        val tried = draft.tried ?: return@LaunchedEffect
        snackbar.showSnackbar(tried)
        actions.onTried()
    }
    Scaffold(
        topBar = {
            OzerTopBar(
                title = stringResource(if (draft.id == null) R.string.action_edit_new else R.string.action_edit_title),
                onBack = actions.onClose,
                actions = {
                    Button(
                        onClick = actions.onSave,
                        enabled = draft.canSave,
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text(stringResource(R.string.action_save)) }
                },
            )
        },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(stringResource(R.string.action_edit_what), Modifier.weight(1f))
                TextButton(
                    onClick = actions.onTry,
                    enabled = draft.does != null,
                    modifier = Modifier.padding(end = 8.dp),
                ) { Text(stringResource(R.string.action_edit_try)) }
            }
            WhatCard(draft, onChange = { choosing = true })
            when (val does = draft.does) {
                is ActionDoes.Toggle -> ConnectedChoice(
                    options = listOf(null, true, false),
                    selected = does.set,
                    label = { set ->
                        stringResource(
                            when (set) {
                                null -> R.string.action_edit_switch_over
                                true -> R.string.action_edit_switch_on
                                false -> R.string.action_edit_switch_off
                            },
                        )
                    },
                    onSelect = actions.onSwitchMode,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
                )

                is ActionDoes.Say -> if (draft.from == null) {
                    OutlinedTextField(
                        value = does.text,
                        onValueChange = actions.onRequest,
                        label = { Text(stringResource(R.string.action_edit_request)) },
                        supportingText = { Text(stringResource(R.string.action_edit_request_hint)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
                    )
                }

                else -> Unit
            }

            SectionTitle(stringResource(R.string.action_edit_name))
            OutlinedTextField(
                value = draft.name,
                onValueChange = actions.onName,
                singleLine = true,
                supportingText = { Text(stringResource(R.string.action_edit_name_hint)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OzerTheme.spacing.screen),
            )

            SectionTitle(stringResource(R.string.action_edit_when))
            WhenChoice(draft.showWhen, actions.onShowWhen)

            SectionTitle(stringResource(R.string.action_edit_where))
            PlaceRow(stringResource(R.string.action_edit_in_quick), draft.inQuick, onChange = actions.onInQuick)
            val tileNote = when {
                !draft.canTile -> stringResource(R.string.action_edit_tile_screen)
                draft.tilesFull && !draft.inTile -> stringResource(R.string.action_edit_tile_full)
                else -> null
            }
            PlaceRow(
                stringResource(R.string.action_edit_in_tile),
                draft.inTile && draft.canTile,
                enabled = tileNote == null,
                note = tileNote,
                onChange = actions.onInTile,
            )
            if (draft.canPin) {
                PlaceRow(
                    stringResource(R.string.action_edit_in_shortcut),
                    draft.inShortcut,
                    // A shortcut that is there is removed on the home screen itself.
                    enabled = !draft.pinned,
                    onChange = actions.onInShortcut,
                )
            }
            Hint(stringResource(R.string.action_edit_widget_hint))

            if (draft.id != null) {
                TextButton(
                    onClick = { deleting = true },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                ) { Text(stringResource(R.string.action_edit_delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (choosing) {
        WhatPicker(
            onPick = {
                choosing = false
                actions.onChoose(it)
            },
            onRequest = {
                choosing = false
                actions.onRequest("")
            },
            onDismiss = { choosing = false },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.action_edit_delete_title, draft.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    actions.onDelete()
                }) { Text(stringResource(R.string.action_edit_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** One place of "איפה להציג", a checkbox with its name, and why it cannot be chosen when it cannot. */
@Composable
private fun PlaceRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    note: String? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = OzerTheme.spacing.screen),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                label,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ALPHA)
                },
            )
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The text of a place that cannot be chosen, as Material dims a disabled control. */
private const val DISABLED_ALPHA = 0.38f

/** "מה יקרה": the chosen action with "החלפה", or a prompt to choose one. */
@Composable
private fun WhatCard(draft: ActionDraft, onChange: () -> Unit) {
    val does = draft.does
    val title = when {
        draft.from != null -> draft.from.label
        does is ActionDoes.Say -> stringResource(R.string.action_edit_request_title)
        else -> stringResource(R.string.action_edit_choose)
    }
    Surface(
        onClick = onChange,
        shape = OzerTheme.shapes.tile,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            IconContainer(icon = OzerIcons.byName(draft.from?.icon ?: "lightbulb"), size = 40.dp)
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                stringResource(if (does == null) R.string.action_edit_pick else R.string.action_edit_change),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The app's actions to choose from, and "בקשה במילים" for anything the assistant understands. */
@Composable
private fun WhatPicker(onPick: (Action) -> Unit, onRequest: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_edit_what)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PickRow(stringResource(R.string.action_edit_request_title), "lightbulb", onRequest)
                ActionCatalog.all.forEach { action -> PickRow(action.label, action.icon) { onPick(action) } }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PickRow(label: String, icon: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(vertical = 4.dp),
        ) {
            Icon(painterResource(OzerIcons.byName(icon)), contentDescription = null)
            Text(label)
        }
    }
}

/**
 * "מתי להציג" (docs/design/screens.md §17): always, in hours, with headphones, in the car. A condition this version can't
 * edit is kept, and shown as "תנאי אחר". Zmanim and a place come with their conditions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhenChoice(show: ShowWhen, onChange: (ShowWhen) -> Unit) {
    var picking by remember { mutableStateOf<Boolean?>(null) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
    ) {
        WhenChip(R.string.action_when_always, show == ShowWhen.Always) { onChange(ShowWhen.Always) }
        WhenChip(R.string.action_when_hours, show is ShowWhen.Hours) {
            if (show !is ShowWhen.Hours) onChange(ShowWhen.Hours(DEFAULT_FROM, DEFAULT_TO))
        }
        WhenChip(R.string.action_when_headphones, show == ShowWhen.Headphones) { onChange(ShowWhen.Headphones) }
        WhenChip(R.string.action_when_car, show == ShowWhen.Car) { onChange(ShowWhen.Car) }
        if (show is ShowWhen.Other) WhenChip(R.string.action_when_other, selected = true) {}
    }
    when (show) {
        is ShowWhen.Hours -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
        ) {
            Text(stringResource(R.string.action_when_from))
            TextButton(onClick = { picking = true }) { Text(HebrewDates.time(show.from)) }
            Text(stringResource(R.string.action_when_to))
            TextButton(onClick = { picking = false }) { Text(HebrewDates.time(show.to)) }
        }

        is ShowWhen.Other -> Hint(stringResource(R.string.action_when_other_hint))

        else -> Unit
    }
    if (show != ShowWhen.Always) Hint(stringResource(R.string.action_when_hint))
    val from = picking
    if (show is ShowWhen.Hours && from != null) {
        val start = if (from) show.from else show.to
        val state = rememberTimePickerState(start.hour, start.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    val time = LocalTime.of(state.hour, state.minute)
                    onChange(if (from) show.copy(from = time) else show.copy(to = time))
                    picking = null
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = null }) { Text(stringResource(R.string.action_cancel)) }
            },
            text = { TimePicker(state = state) },
        )
    }
}

@Composable
private fun WhenChip(@StringRes label: Int, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(stringResource(label)) })
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
    )
}

/** "בשעות" starts as the evening, as in the sketch. */
private val DEFAULT_FROM: LocalTime = LocalTime.of(19, 0)
private val DEFAULT_TO: LocalTime = LocalTime.of(23, 0)
