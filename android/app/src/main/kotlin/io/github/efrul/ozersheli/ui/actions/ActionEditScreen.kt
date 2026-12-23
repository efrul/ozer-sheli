package io.github.efrul.ozersheli.ui.actions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.ShortcutPicture
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.automations.IfPanel
import io.github.efrul.ozersheli.ui.automations.Preview
import io.github.efrul.ozersheli.ui.common.AccessRow
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.ConnectedChoice
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SectionTitle
import io.github.efrul.ozersheli.ui.common.typingArea
import io.github.efrul.ozersheli.ui.home.call
import io.github.efrul.ozersheli.ui.icons.IconPanel
import kotlinx.serialization.json.JsonObject

/** What the editor does with its buttons. */
data class ActionEditActions(
    val onName: (String) -> Unit = {},
    val onIcon: (ShortcutIcon) -> Unit = {},
    val onChoose: (Action) -> Unit = {},
    val onRequest: (String) -> Unit = {},
    val onSwitchMode: (Boolean?) -> Unit = {},
    val onInQuick: (Boolean) -> Unit = {},
    val onInTile: (Boolean) -> Unit = {},
    val onInShortcut: (Boolean) -> Unit = {},
    val onShowWhen: (ShowWhen) -> Unit = {},
    /** Asks for what the condition of "מתי להציע" needs. */
    val onGrant: (Access) -> Unit = {},
    val preview: Preview = { null },
    val onTry: () -> Unit = {},
    val onTried: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/**
 * The editor of a personal action (U17, docs/design/screens.md §17, sketch `action-edit`): what happens, with
 * "ניסיון" that runs it without saving; its name; when it is suggested, with the conditions of automations, which come as
 * [tools]; and where it is shown.
 */
@Composable
fun ActionEditScreen(draft: ActionDraft, actions: ActionEditActions, tools: List<AutomationTool>? = null) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var ruling by remember { mutableStateOf(false) }
    var drawing by rememberSaveable { mutableStateOf(false) }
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
                .typingArea()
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
            ) {
                val icon = stringResource(R.string.action_edit_icon, stringResource(draft.drawn.label))
                ShortcutPicture(
                    icon = draft.drawn,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { drawing = true }
                        .semantics { contentDescription = icon },
                )
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = actions.onName,
                    singleLine = true,
                    supportingText = { Text(stringResource(R.string.action_edit_name_hint)) },
                    modifier = Modifier.weight(1f),
                )
            }

            SectionTitle(stringResource(R.string.action_edit_when))
            WhenChoice(
                draft = draft,
                onPick = { ruling = true },
                onClear = { actions.onShowWhen(ShowWhen.Always) },
                onGrant = actions.onGrant,
            )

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
    if (drawing) {
        IconPanel(
            chosen = draft.drawn,
            onPick = { icon ->
                drawing = false
                actions.onIcon(icon)
            },
            onDismiss = { drawing = false },
        )
    }
    if (ruling) {
        IfPanel(
            tools = tools,
            current = draft.showWhen.call(),
            preview = actions.preview,
            onPick = { call ->
                ruling = false
                actions.onShowWhen(ShowWhen.of(call.call, JsonObject(call.args)))
            },
            onDismiss = { ruling = false },
            title = stringResource(R.string.action_edit_when),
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
 * "מתי להציע" (docs/design/screens.md §17): the condition in words, or that there is none. A tap opens the conditions of
 * automations, and ✕ takes it out.
 */
@Composable
private fun WhenChoice(draft: ActionDraft, onPick: () -> Unit, onClear: () -> Unit, onGrant: (Access) -> Unit) {
    val piece = draft.condition
    RowGroup {
        GroupRow(
            title = piece?.text ?: stringResource(R.string.suggest_hide),
            detail = stringResource(if (piece == null) R.string.action_when_none else R.string.action_when_hint),
            plainIcon = piece?.icon ?: OzerIcons.Tune,
            trailing = if (piece == null) {
                null
            } else {
                { ActionIcon(OzerIcons.Close, stringResource(R.string.action_when_clear), onClear) }
            },
            onClick = onPick,
        )
        if (draft.missing != null) AccessRow(draft.missing, granted = false, onGrant = onGrant)
    }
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
