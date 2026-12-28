package io.github.efrul.ozersheli.ui.actions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupSwitchRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.ShortcutPicture
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.automations.AddRow
import io.github.efrul.ozersheli.ui.automations.AppPicks
import io.github.efrul.ozersheli.ui.automations.DeleteDialog
import io.github.efrul.ozersheli.ui.automations.DoPanel
import io.github.efrul.ozersheli.ui.automations.IfPanel
import io.github.efrul.ozersheli.ui.automations.NameField
import io.github.efrul.ozersheli.ui.automations.PageLeaveDialog
import io.github.efrul.ozersheli.ui.automations.PageMenu
import io.github.efrul.ozersheli.ui.automations.PageMenuItem
import io.github.efrul.ozersheli.ui.automations.PartMenu
import io.github.efrul.ozersheli.ui.automations.PlacePicks
import io.github.efrul.ozersheli.ui.automations.Preview
import io.github.efrul.ozersheli.ui.automations.RemovedMessage
import io.github.efrul.ozersheli.ui.automations.RunNowButton
import io.github.efrul.ozersheli.ui.automations.StepRowActions
import io.github.efrul.ozersheli.ui.automations.StepRows
import io.github.efrul.ozersheli.ui.automations.TryButton
import io.github.efrul.ozersheli.ui.automations.TryRow
import io.github.efrul.ozersheli.ui.common.AccessRow
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.ConnectedChoice
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.typingArea
import io.github.efrul.ozersheli.ui.home.call
import io.github.efrul.ozersheli.ui.icons.IconPanel
import io.github.efrul.ozersheli.ui.navigation.rememberLinkWaits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.Serializable

/** What the page does. An index is of the part that is changed, or null for one that is added. */
class ActionEditActions(
    val onName: (String) -> Unit = {},
    val onIcon: (ShortcutIcon) -> Unit = {},
    /** Whether something can come after what is there; it says why not. */
    val onAdd: suspend () -> Boolean = { true },
    /** One of the app's own actions. */
    val onChoose: suspend (Int?, Action) -> Unit = { _, _ -> },
    val onStep: suspend (Int?, PlanStep) -> Unit = { _, _ -> },
    /** A request in words; false when it was not understood as a step. */
    val onWords: suspend (Int?, String) -> Boolean = { _, _ -> true },
    val onRemove: (Int) -> Unit = {},
    /** The step that was removed last, back in its place; and that it is too late for that. */
    val onPutBack: () -> Unit = {},
    val onRemovedGone: () -> Unit = {},
    val onMove: (List<String>) -> Unit = {},
    val onTryStep: (Int) -> Unit = {},
    val onSwitchMode: (Boolean?) -> Unit = {},
    val onAskFirst: (Boolean) -> Unit = {},
    val onInQuick: (Boolean) -> Unit = {},
    val onInTile: (Boolean) -> Unit = {},
    val onInShortcut: (Boolean) -> Unit = {},
    val onShowWhen: (ShowWhen) -> Unit = {},
    /** Asks for what a step or the condition of "מתי להציע" needs. */
    val onGrant: (Access) -> Unit = {},
    val preview: Preview = { null },
    /** Runs it as it is on the page, saved or not. */
    val onTry: () -> Unit = {},
    /** Saves; true when the page is being left. */
    val onSave: (Boolean) -> Unit = {},
    /** "להפעיל לבד": an automation that does the same. */
    val onByItself: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onClose: () -> Unit = {},
    /** What a step can open in other apps. */
    val picks: AppPicks = AppPicks(),
)

/** The panel of what happens: [index] is of the part it is for, or null for a new one; first [menu], or the tiles. */
private data class Doing(val index: Int? = null, val menu: Boolean = false) : Serializable

/**
 * The page of a personal action (U17, docs/design/screens.md §17), made as that of an automation: its name with its
 * icon, what happens, one after another, when it is suggested, with the conditions of automations, which come as
 * [tools], and where it is shown. "ניסיון" runs it as it is on the page; "הרצה עכשיו" takes the place of "שמירה" when
 * nothing was changed, and leaving with changes asks, also for a screen that is opened from outside.
 */
@Composable
fun ActionEditScreen(
    draft: ActionDraft,
    actions: ActionEditActions,
    tools: List<AutomationTool>? = null,
    messages: Flow<String> = emptyFlow(),
) {
    var doing by rememberSaveable { mutableStateOf<Doing?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var ruling by rememberSaveable { mutableStateOf(false) }
    var drawing by rememberSaveable { mutableStateOf(false) }
    val saved = draft.id != null
    val changed = draft.changed && draft.loaded
    val forgetLink = rememberLinkWaits(changed) { leaving = true }
    val back = {
        forgetLink()
        if (changed) leaving = true else actions.onClose()
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(messages) {
        messages.collect { message ->
            // It could not be saved, and stays.
            forgetLink()
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }
    RemovedMessage(draft.removed?.words, snackbar, actions.onPutBack, actions.onRemovedGone)
    BackHandler(onBack = back)
    Scaffold(
        topBar = {
            OzerTopBar(title = "", onBack = back) {
                if (!draft.loaded) return@OzerTopBar
                if (saved && !draft.changed) {
                    RunNowButton(actions.onTry)
                } else {
                    TryButton(actions.onTry, enabled = draft.complete)
                    Button(
                        onClick = { actions.onSave(false) },
                        enabled = draft.complete && !draft.saving,
                        modifier = Modifier.padding(start = 4.dp, end = if (saved) 0.dp else 10.dp),
                    ) { Text(stringResource(R.string.action_save)) }
                }
                if (saved) {
                    val alone = PageMenuItem(R.string.action_edit_by_itself, OzerIcons.Bolt, actions.onByItself)
                    val delete = PageMenuItem(R.string.action_delete, OzerIcons.Delete) { deleting = true }
                    PageMenu(listOfNotNull(alone.takeIf { draft.edit.goesOn && !draft.changed }, delete))
                }
            }
        },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        if (!draft.loaded) {
            LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        val scroll = rememberScrollState()
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
                .imePadding()
                .typingArea()
                .verticalScroll(scroll)
                .padding(bottom = 24.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 4.dp),
            ) {
                val icon = stringResource(R.string.action_edit_icon, stringResource(draft.drawn.label))
                ShortcutPicture(
                    icon = draft.drawn,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { drawing = true }
                        .semantics { contentDescription = icon },
                )
                NameField(
                    name = draft.edit.name,
                    hint = draft.called.ifEmpty { stringResource(R.string.action_edit_new) },
                    onName = actions.onName,
                    modifier = Modifier.weight(1f),
                )
            }

            What(draft, actions, scroll = scroll, onDoing = { doing = it })

            GroupTitle(
                stringResource(R.string.action_edit_when),
                note = stringResource(R.string.automation_page_optional),
            )
            WhenChoice(
                draft = draft,
                onPick = { ruling = true },
                onClear = { actions.onShowWhen(ShowWhen.Always) },
                onGrant = actions.onGrant,
            )

            GroupTitle(stringResource(R.string.action_edit_where))
            Where(draft, actions)
        }
    }
    doing?.let { open -> DoingPanel(open, draft, actions, onDoing = { doing = it }) }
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
        val places by produceState(emptyList<SavedPlace>(), actions.picks) { value = actions.picks.places() }
        IfPanel(
            tools = tools,
            current = draft.edit.showWhen.call(),
            preview = actions.preview,
            onPick = { call ->
                ruling = false
                actions.onShowWhen(ShowWhen.of(call.call, JsonObject(call.args)))
            },
            onDismiss = { ruling = false },
            title = stringResource(R.string.action_edit_when),
            places = PlacePicks(places),
            picks = actions.picks,
        )
    }
    if (leaving) {
        PageLeaveDialog(
            title = if (saved) R.string.automation_leave_title else R.string.action_edit_leave_new_title,
            body = if (saved) R.string.action_edit_leave_body else R.string.automation_leave_new_body,
            onSave = if (draft.complete) {
                {
                    leaving = false
                    actions.onSave(true)
                }
            } else {
                null
            },
            onDiscard = {
                leaving = false
                actions.onClose()
            },
            onDismiss = {
                leaving = false
                forgetLink()
            },
        )
    }
    if (deleting) {
        DeleteDialog(
            title = stringResource(R.string.action_edit_delete_title, draft.name),
            body = null,
            onDelete = {
                deleting = false
                actions.onDelete()
            },
            onDismiss = { deleting = false },
        )
    }
}

/** "מה יקרה": a row for each thing that happens, and for a switch alone which way it goes. */
@Composable
private fun ColumnScope.What(
    draft: ActionDraft,
    actions: ActionEditActions,
    scroll: ScrollState,
    onDoing: (Doing) -> Unit,
) {
    val edit = draft.edit
    val scope = rememberCoroutineScope()
    GroupTitle(
        stringResource(R.string.action_edit_what),
        note = stringResource(R.string.automation_page_in_order).takeIf { edit.parts.size > 1 },
    )
    RowGroup {
        StepRows(
            lines = draft.lines,
            actions = StepRowActions(
                // What is alone is tried at the top of the page, and taken away by its ×.
                onClick = { onDoing(Doing(it, menu = edit.parts.size > 1)) },
                onRemove = actions.onRemove,
                onMove = actions.onMove,
                onGrant = actions.onGrant,
            ),
            scroll = scroll,
        )
        if (edit.goesOn) {
            AddRow(R.string.automation_add_do, first = edit.parts.isEmpty()) {
                scope.launch { if (actions.onAdd()) onDoing(Doing()) }
            }
        }
    }
    (edit.whole as? ActionDoes.Toggle)?.let { does ->
        ConnectedChoice(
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
    }
    if (edit.parts.any { it is ActionPart.Step }) {
        GroupTitle(stringResource(R.string.command_approval))
        RowGroup {
            GroupSwitchRow(
                title = stringResource(R.string.command_ask_first),
                detail = stringResource(R.string.command_ask_first_body),
                icon = OzerIcons.CheckCircle,
                checked = edit.askFirst,
                onChange = actions.onAskFirst,
            )
        }
    }
}

/** What a row of "מה יקרה" can do, or what to put in its place, or after the others. */
@Composable
private fun DoingPanel(open: Doing, draft: ActionDraft, actions: ActionEditActions, onDoing: (Doing?) -> Unit) {
    val scope = rememberCoroutineScope()
    val index = open.index
    val close = { onDoing(null) }
    if (open.menu && index != null) {
        PartMenu(
            title = draft.lines.getOrNull(index)?.piece?.text.orEmpty(),
            onDismiss = close,
            onChange = { onDoing(Doing(index)) },
            onRemove = { actions.onRemove(index) },
        ) {
            TryRow {
                close()
                actions.onTryStep(index)
            }
        }
        return
    }
    val parts = draft.edit.parts
    // Only what is alone can be more than a step: a screen that opens, or listening.
    val alone = parts.isEmpty() || (parts.size == 1 && index == 0)
    val part = index?.let(parts::getOrNull)
    DoPanel(
        onPick = {
            close()
            scope.launch { actions.onStep(index, it) }
        },
        onWords = { actions.onWords(index, it) },
        onDismiss = close,
        start = ((part as? ActionPart.Whole)?.does as? ActionDoes.Say)?.text.orEmpty(),
        startUnclear = false,
        asks = true,
        current = (part as? ActionPart.Step)?.step?.let { PlanCall(it.call, it.args) },
        picks = actions.picks,
        ready = remember(alone) {
            if (alone) {
                ActionCatalog.all
            } else {
                ActionCatalog.all.filter { it.does is ActionDoes.Toggle || it.does is ActionDoes.Say }
            }
        },
        onReady = {
            close()
            scope.launch { actions.onChoose(index, it) }
        },
    )
}

/** "איפה להציג": each place with a switch, and why one cannot be chosen when it cannot. */
@Composable
private fun Where(draft: ActionDraft, actions: ActionEditActions) {
    val edit = draft.edit
    val tile = when {
        !edit.canTile -> stringResource(R.string.action_edit_tile_screen)
        draft.tilesFull && !edit.inTile -> stringResource(R.string.action_edit_tile_full)
        else -> null
    }
    RowGroup {
        GroupSwitchRow(
            title = stringResource(R.string.action_edit_in_quick),
            plainIcon = OzerIcons.Home,
            checked = edit.inQuick,
            onChange = actions.onInQuick,
        )
        GroupSwitchRow(
            title = stringResource(R.string.action_edit_in_tile),
            detail = tile,
            plainIcon = OzerIcons.Grid,
            checked = edit.inTile && edit.canTile,
            enabled = tile == null,
            onChange = actions.onInTile,
        )
        if (draft.canPin) {
            GroupSwitchRow(
                title = stringResource(R.string.action_edit_in_shortcut),
                detail = stringResource(R.string.action_edit_pinned).takeIf { draft.pinned },
                plainIcon = OzerIcons.Smartphone,
                checked = edit.inShortcut,
                // A shortcut that is there is removed on the home screen itself.
                enabled = !draft.pinned,
                onChange = actions.onInShortcut,
            )
        }
    }
    for (hint in listOf(R.string.action_edit_widget_hint, R.string.action_edit_name_hint)) {
        Text(
            stringResource(hint),
            style = rowDetailStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                .padding(top = 8.dp),
        )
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
