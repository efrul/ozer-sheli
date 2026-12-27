package io.github.efrul.ozersheli.ui.automations

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupSwitchRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.isLargeFont
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.ConditionNode
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.surfaces.IconGuess
import io.github.efrul.ozersheli.ui.common.AccessRow
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.typingArea
import io.github.efrul.ozersheli.ui.icons.IconPanel
import io.github.efrul.ozersheli.ui.places.PlaceActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** What the page of an automation can do. An index is of the part that is changed, or null for one that is added. */
class AutomationActions(
    val onBack: () -> Unit = {},
    val onName: (String) -> Unit = {},
    val onEnabled: (Boolean) -> Unit = {},
    /** The way at an index to say the command. */
    val onWay: (Int, String) -> Unit = { _, _ -> },
    val onTrigger: (PlanCall) -> Unit = {},
    val onCondition: (Int?, ConditionNode) -> Unit = { _, _ -> },
    val onRemoveCondition: (Int) -> Unit = {},
    val onStep: (Int?, PlanStep) -> Unit = { _, _ -> },
    /** A step in words; false when they were not understood as one. */
    val onWords: suspend (Int?, String) -> Boolean = { _, _ -> false },
    val onRemoveStep: (Int) -> Unit = {},
    val onTryStep: (Int) -> Unit = {},
    val onRestore: (Boolean) -> Unit = {},
    val onNotify: (Boolean) -> Unit = {},
    val onAskFirst: (Boolean) -> Unit = {},
    val onGrant: (Access) -> Unit = {},
    /** Saves the place the phone is at as the one the trigger waits for. */
    val onSavePlace: () -> Unit = {},
    /** Finds a new place, and adds it. */
    val places: PlaceActions = PlaceActions(),
    val onAddPlace: suspend (SavedPlace) -> SavedPlace = { it },
    /** Saves; true when the page is being left. */
    val onSave: (Boolean) -> Unit = {},
    val onRunNow: () -> Unit = {},
    /** Puts it on the phone's home screen with an icon; null where the launcher takes none. */
    val onPin: ((ShortcutIcon) -> Unit)? = null,
    val onDelete: () -> Unit = {},
    val preview: Preview = { null },
    /** What a step can open in other apps. */
    val picks: AppPicks = AppPicks(),
)

/** The panel that is open over the page: what is picked, which part it changes, and the words it starts from. */
private data class Picking(val what: What, val index: Int? = null, val start: String = "") {
    enum class What { WHEN, IF, DO, CONDITION, STEP }
}

/**
 * One automation (docs/design/screens.md §7), on the same page to see and to change: its name, its switch, "מתי",
 * "רק אם", "מה לעשות", "בסיום", and how its last runs went. A tap on a part changes it; "שמירה" comes in the place of
 * "הרצה עכשיו" once something did, and leaving then asks. A new one starts here too, without a switch and runs.
 *
 * A command has the ways to say it ([ways]) in the place of its name and of "מתי": they are both.
 */
@Composable
fun AutomationScreen(
    state: AutomationPage,
    name: String,
    actions: AutomationActions,
    modifier: Modifier = Modifier,
    ways: List<String> = emptyList(),
    messages: Flow<String> = emptyFlow(),
) {
    var picking by remember { mutableStateOf<Picking?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var pinning by rememberSaveable { mutableStateOf(false) }
    val command = state.command
    val said = remember(ways) { SaidCommands.phrases(SaidCommands.trigger(ways)) }
    val changed = state.changed || !state.saved ||
        (if (command) said != state.phrases else name.trim() != state.name)
    val complete = state.complete && (!command || said.isNotEmpty())
    val back = { if (changed && complete && !state.gone) leaving = true else actions.onBack() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(messages) {
        messages.collect { message ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }
    BackHandler(onBack = back)
    Scaffold(
        modifier = modifier,
        topBar = {
            val title = when {
                state.loading || !command -> ""
                state.saved -> stringResource(R.string.create_command)
                else -> stringResource(R.string.command_new)
            }
            OzerTopBar(title = title, onBack = back) {
                when {
                    state.loading || state.gone -> Unit

                    changed -> Button(
                        onClick = { actions.onSave(false) },
                        enabled = complete && !state.saving,
                        modifier = Modifier.padding(end = if (state.saved) 0.dp else 10.dp),
                    ) { Text(stringResource(R.string.action_save)) }

                    // Beside its words in a large font there is no room for the name of the screen.
                    isLargeFont -> FilledTonalIconButton(onClick = actions.onRunNow) {
                        Icon(painterResource(OzerIcons.Run), stringResource(R.string.automation_run_now))
                    }

                    else -> FilledTonalButton(
                        onClick = actions.onRunNow,
                        contentPadding = PaddingValues(start = 12.dp, end = 18.dp),
                    ) {
                        Icon(painterResource(OzerIcons.Run), contentDescription = null, Modifier.size(20.dp))
                        Text(stringResource(R.string.automation_run_now), Modifier.padding(start = 6.dp))
                    }
                }
                if (state.saved && !state.gone) {
                    val pin = { pinning = true }
                    PageMenu(onPin = pin.takeIf { actions.onPin != null }, onDelete = { deleting = true })
                }
            }
        },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        when {
            state.loading -> LoadingPage(Modifier.padding(padding))

            state.gone -> EmptyState(
                icon = OzerIcons.Delete,
                title = stringResource(if (command) R.string.command_gone else R.string.automation_gone),
                body = "",
                modifier = Modifier.padding(padding),
            )

            else -> Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .imePadding()
                    .typingArea()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
            ) {
                PageParts(state, name, ways, actions, onPick = { picking = it })
            }
        }
    }
    picking?.let { open ->
        PagePanel(open, state, actions, onPick = { picking = it }, onDismiss = { picking = null })
    }
    if (pinning) {
        val called = said.firstOrNull() ?: name.ifBlank { state.trigger?.piece?.text.orEmpty() }
        IconPanel(
            chosen = IconGuess.of(called) ?: ShortcutIcon.AUTOMATION,
            onPick = { icon ->
                pinning = false
                actions.onPin?.invoke(icon)
            },
            onDismiss = { pinning = false },
        )
    }
    if (leaving) {
        LeaveDialog(
            saved = state.saved,
            command = command,
            onSave = {
                leaving = false
                actions.onSave(true)
            },
            onDiscard = {
                leaving = false
                actions.onBack()
            },
            onDismiss = { leaving = false },
        )
    }
    if (deleting) {
        DeleteDialog(
            command = command,
            onDelete = {
                deleting = false
                actions.onDelete()
            },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun ColumnScope.PageParts(
    state: AutomationPage,
    name: String,
    ways: List<String>,
    actions: AutomationActions,
    onPick: (Picking) -> Unit,
) {
    if (!state.command) {
        NameField(
            name = name,
            hint = state.trigger?.piece?.text ?: stringResource(R.string.automation_edit_new),
            onName = actions.onName,
        )
    }
    if (state.saved) EnabledBar(state, actions.onEnabled)

    if (state.command) {
        val other = { onPick(Picking(Picking.What.WHEN)) }
        CommandWords(ways, state.note, actions.onWay, onOther = other.takeIf { state.wasAutomation })
    } else {
        GroupTitle(stringResource(R.string.automation_page_when))
        RowGroup { WhenRows(state, actions, onPick) }
    }

    GroupTitle(stringResource(R.string.automation_page_if), note = stringResource(R.string.automation_page_optional))
    RowGroup {
        state.conditions.forEachIndexed { index, row ->
            PartRow(
                piece = row.piece,
                detail = when (row.holds) {
                    true -> stringResource(R.string.automation_edit_holds)
                    false -> stringResource(R.string.automation_edit_holds_not)
                    null -> null
                },
                missing = row.missing,
                onGrant = actions.onGrant,
                onRemove = { actions.onRemoveCondition(index) },
                onClick = { onPick(Picking(Picking.What.CONDITION, index)) },
            )
        }
        AddRow(R.string.automation_add_if, first = false) { onPick(Picking(Picking.What.IF)) }
    }

    GroupTitle(
        stringResource(R.string.automation_page_do),
        note = stringResource(R.string.automation_page_in_order).takeIf { state.steps.size > 1 },
    )
    RowGroup {
        state.steps.forEachIndexed { index, row ->
            PartRow(
                piece = row.piece,
                detail = stringResource(R.string.automation_opens_panel).takeIf { row.opensPanel },
                missing = row.missing,
                onGrant = actions.onGrant,
                onRemove = { actions.onRemoveStep(index) },
                onClick = { onPick(Picking(Picking.What.STEP, index)) },
            )
        }
        state.unclear?.let { words ->
            GroupRow(
                title = stringResource(R.string.command_unclear, words),
                detail = stringResource(R.string.command_unclear_how),
                plainIcon = OzerIcons.Report,
                tone = RowTone.ERROR,
                onClick = { onPick(Picking(Picking.What.DO, start = words)) },
            )
        }
        if (state.waitsForTap) {
            GroupRow(
                title = stringResource(R.string.automation_screen_waits),
                detail = stringResource(R.string.automation_screen_waits_how),
                plainIcon = OzerIcons.OpenInNew,
                trailingIcon = OzerIcons.Forward,
                onClick = { actions.onGrant(Access.OVERLAY) },
            )
        }
        // One accent on the page: first when it comes, and then what it does.
        val waiting = state.trigger != null && (!state.command || ways.any { it.isNotBlank() })
        AddRow(R.string.automation_add_do, first = waiting && state.steps.isEmpty() && state.unclear == null) {
            onPick(Picking(Picking.What.DO))
        }
    }

    HowItRuns(state, actions)

    if (state.runs.isNotEmpty()) {
        GroupTitle(stringResource(R.string.automation_runs_title))
        RowGroup { state.runs.forEach { RunItem(it) } }
    }
}

/**
 * How it runs: a command may ask before it does anything; an automation, which comes by itself, puts back what it
 * changed once its trigger ends, and tells of every run.
 */
@Composable
private fun ColumnScope.HowItRuns(state: AutomationPage, actions: AutomationActions) {
    if (state.command) {
        GroupTitle(stringResource(R.string.command_approval))
        RowGroup {
            GroupSwitchRow(
                title = stringResource(R.string.command_ask_first),
                detail = stringResource(R.string.command_ask_first_body),
                icon = OzerIcons.CheckCircle,
                checked = state.askFirst,
                onChange = actions.onAskFirst,
            )
        }
        return
    }
    GroupTitle(stringResource(R.string.automation_page_end))
    RowGroup {
        state.end?.let { end ->
            GroupSwitchRow(
                title = stringResource(R.string.automation_restore),
                detail = if (end.stays.isEmpty()) {
                    end.text
                } else {
                    stringResource(R.string.automation_restore_not, end.text, end.stays.joinToString(", "))
                },
                icon = OzerIcons.Undo,
                checked = end.restore,
                onChange = actions.onRestore,
            )
        }
        GroupSwitchRow(
            title = stringResource(R.string.automation_notify),
            detail = stringResource(R.string.automation_notify_body),
            icon = OzerIcons.Reminder,
            checked = state.notify,
            onChange = actions.onNotify,
        )
    }
}

/** "מתי": the trigger, and what it lacks: an access, or the position of its place. */
@Composable
private fun ColumnScope.WhenRows(state: AutomationPage, actions: AutomationActions, onPick: (Picking) -> Unit) {
    val open = { onPick(Picking(Picking.What.WHEN)) }
    val trigger = state.trigger
    if (trigger == null) {
        AddRow(R.string.automation_add_when, first = true, open)
        return
    }
    GroupRow(
        title = trigger.piece.text,
        icon = trigger.piece.icon,
        trailingIcon = OzerIcons.Edit,
        onClick = open,
    )
    when {
        trigger.missing != null -> AccessRow(trigger.missing, granted = false, onGrant = actions.onGrant)

        trigger.problem == null -> Unit

        trigger.place != null -> GroupRow(
            title = stringResource(R.string.automation_place_unknown, trigger.place.words.name),
            detail = stringResource(R.string.automation_place_how),
            plainIcon = OzerIcons.Place,
            tone = RowTone.ERROR,
            trailing = { RowButton(stringResource(R.string.automation_place_save), RowTone.ERROR) },
            onClick = actions.onSavePlace,
        )

        else -> GroupRow(title = trigger.problem, plainIcon = OzerIcons.Report, tone = RowTone.ERROR)
    }
}

/** A condition or a step: a tap changes it, and × takes it away. */
@Composable
private fun ColumnScope.PartRow(
    piece: Piece,
    detail: String?,
    missing: Access?,
    onGrant: (Access) -> Unit,
    onRemove: () -> Unit,
    onClick: () -> Unit,
) {
    val remove = stringResource(R.string.automation_remove, piece.text)
    GroupRow(
        title = piece.text,
        detail = detail,
        icon = piece.icon,
        trailing = {
            IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
                Icon(
                    painterResource(OzerIcons.Close),
                    contentDescription = remove,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        onClick = onClick,
    )
    if (missing != null) AccessRow(missing, granted = false, onGrant = onGrant)
}

/** "+ פעולה"; with [first] it is what is left to do, and stands out. */
@Composable
private fun AddRow(label: Int, first: Boolean, onClick: () -> Unit) {
    GroupRow(
        title = stringResource(label),
        plainIcon = OzerIcons.Add,
        tone = if (first) RowTone.HIGHLIGHT else RowTone.ACTION,
        strong = first,
        onClick = onClick,
    )
}

/** The name, in large letters without a frame; without one, when it fires stands for it. */
@Composable
private fun NameField(name: String, hint: String, onName: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.automation_page_name)
    val style = MaterialTheme.typography.titleLarge.copy(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Medium,
        color = colors.onSurface,
    )
    BasicTextField(
        value = name,
        onValueChange = { onName(it.replace("\n", " ")) },
        textStyle = style,
        cursorBrush = SolidColor(colors.primary),
        maxLines = 3,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 4.dp)
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Box {
                if (name.isEmpty()) {
                    Text(
                        hint,
                        style = style,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {
                        },
                    )
                }
                field()
            }
        },
    )
}

/** "פעילה", with when it runs next, as one large switch: it takes effect at once. */
@Composable
private fun EnabledBar(state: AutomationPage, onEnabled: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val on = state.enabled
    Surface(
        shape = CircleShape,
        color = if (on) colors.primaryContainer else colors.surfaceContainer,
        contentColor = if (on) colors.onPrimaryContainer else colors.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(top = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .toggleable(value = on, role = Role.Switch, onValueChange = onEnabled)
                .heightIn(min = 62.dp)
                .padding(start = 22.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (on) R.string.automation_enabled else R.string.automation_off),
                    style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
                )
                if (on && state.status.isNotEmpty()) Text(state.status, style = rowDetailStyle)
            }
            Switch(checked = on, onCheckedChange = null)
        }
    }
}

@Composable
private fun PageMenu(onPin: (() -> Unit)?, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ActionIcon(OzerIcons.More, stringResource(R.string.automations_more), { menu = true })
        OzerMenu(open = menu, onDismiss = { menu = false }) {
            if (onPin != null) {
                MenuItem(stringResource(R.string.automation_add_to_home), OzerIcons.Pin) {
                    menu = false
                    onPin()
                }
            }
            MenuItem(stringResource(R.string.action_delete), OzerIcons.Delete) {
                menu = false
                onDelete()
            }
        }
    }
}

@Composable
private fun PagePanel(
    open: Picking,
    state: AutomationPage,
    actions: AutomationActions,
    onPick: (Picking) -> Unit,
    onDismiss: () -> Unit,
) {
    val index = open.index
    when (open.what) {
        Picking.What.WHEN -> WhenPanel(
            tools = state.tools,
            current = state.trigger?.call,
            preview = actions.preview,
            onPick = {
                onDismiss()
                actions.onTrigger(it)
            },
            onDismiss = onDismiss,
            places = PlacePicks(state.places, actions.places, actions.onAddPlace),
        )

        Picking.What.IF -> IfPanel(
            tools = state.tools,
            current = index?.let { state.conditions.getOrNull(it)?.node?.calls()?.singleOrNull() },
            preview = actions.preview,
            onPick = {
                onDismiss()
                actions.onCondition(index, ConditionNode.Call(it))
            },
            onDismiss = onDismiss,
        )

        Picking.What.DO -> DoPanel(
            onPick = {
                onDismiss()
                actions.onStep(index, it)
            },
            onWords = { actions.onWords(index, it) },
            onDismiss = onDismiss,
            start = open.start,
            current = index?.let { state.steps.getOrNull(it)?.step }?.let { PlanCall(it.call, it.args) },
            picks = actions.picks,
        )

        Picking.What.STEP -> PartMenu(
            title = state.steps.getOrNull(index ?: 0)?.piece?.text.orEmpty(),
            onDismiss = onDismiss,
            onChange = { onPick(Picking(Picking.What.DO, index)) },
            onRemove = { index?.let(actions.onRemoveStep) },
        ) {
            GroupRow(
                title = stringResource(R.string.automation_try),
                icon = OzerIcons.Run,
                onClick = {
                    onDismiss()
                    index?.let(actions.onTryStep)
                },
            )
        }

        Picking.What.CONDITION -> {
            val row = state.conditions.getOrNull(index ?: 0) ?: return
            PartMenu(
                title = row.piece.text,
                onDismiss = onDismiss,
                onChange = { onPick(Picking(Picking.What.IF, index)) },
                onRemove = { index?.let(actions.onRemoveCondition) },
            ) {
                GroupRow(
                    title = stringResource(R.string.automation_opposite, row.opposite),
                    icon = OzerIcons.Contrast,
                    onClick = {
                        onDismiss()
                        val node = row.node
                        actions.onCondition(
                            index,
                            if (node is ConditionNode.Not) node.item else ConditionNode.Not(node),
                        )
                    },
                )
            }
        }
    }
}

/** What can be done with one part: [first], another one in its place, and taking it away. */
@Composable
private fun PartMenu(
    title: String,
    onDismiss: () -> Unit,
    onChange: () -> Unit,
    onRemove: () -> Unit,
    first: @Composable ColumnScope.() -> Unit,
) {
    Panel(onDismiss = onDismiss, title = title, full = true) {
        RowGroup {
            first()
            GroupRow(title = stringResource(R.string.automation_change), icon = OzerIcons.Edit, onClick = onChange)
            GroupRow(
                title = stringResource(R.string.automation_try_remove),
                icon = OzerIcons.Delete,
                onClick = {
                    onDismiss()
                    onRemove()
                },
            )
        }
    }
}

/** Leaving with changes that were not saved. */
@Composable
private fun LeaveDialog(
    saved: Boolean,
    command: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = when {
        saved -> R.string.automation_leave_title
        command -> R.string.command_leave_new_title
        else -> R.string.automation_leave_new_title
    }
    val body = when {
        !saved -> R.string.automation_leave_new_body
        command -> R.string.command_leave_body
        else -> R.string.automation_leave_body
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = { TextButton(onClick = onSave) { Text(stringResource(R.string.action_save)) } },
        dismissButton = {
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.automation_leave_discard)) }
        },
    )
}

@Composable
private fun DeleteDialog(command: Boolean, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val title = if (command) R.string.command_delete_title else R.string.automation_delete_title
    val body = if (command) R.string.command_delete_body else R.string.automation_delete_body
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
