package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowIcon
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.isLargeFont
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.common.AccessRow
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.DragHandle
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.lifted
import io.github.efrul.ozersheli.ui.common.rememberReorder
import io.github.efrul.ozersheli.ui.common.reorderActions
import io.github.efrul.ozersheli.ui.common.reorderHost
import io.github.efrul.ozersheli.ui.common.reorderItem

/*
 * What the page of an automation and the page of a personal action are both made of (docs/design/screens.md §7, §17):
 * the name in large letters, the rows of what happens, "+ פעולה", the panel of a row, "⋮", and the question on leaving.
 */

/** One row of what happens. [key] stays with it wherever it is moved to. */
@Immutable
data class StepLine(val key: String, val piece: Piece, val detail: String? = null, val missing: Access? = null)

/** What the rows of [StepRows] do; an index is of the row as it is saved, also while the order is being changed. */
@Immutable
class StepRowActions(
    val onClick: (Int) -> Unit = {},
    val onRemove: (Int) -> Unit = {},
    /** The [StepLine.key]s in their new order. */
    val onMove: (List<String>) -> Unit = {},
    val onGrant: (Access) -> Unit = {},
)

/** The tag of the dots that a step is dragged by, before its key. */
internal const val STEP_HANDLE_TAG = "step-handle-"

/** The steps, in the order they happen: from two on, each is dragged by the dots at its start. */
@Composable
fun StepRows(lines: List<StepLine>, actions: StepRowActions, scroll: ScrollState? = null) {
    if (lines.isEmpty()) return
    val saved = lines.map { it.key }
    val reorder = rememberReorder(saved)
    val movable = lines.size > 1
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .reorderHost(reorder, scroll),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        // The key comes first in each turn: a row that is made anew in its new place would drop what is dragged by it.
        for (id in reorder.arrange(saved)) {
            key(id) {
                val index = saved.indexOf(id)
                val line = lines[index]
                val held = reorder.held == id
                Column(
                    modifier = Modifier
                        .reorderItem(reorder, id)
                        .lifted(held, OzerTheme.shapes.card),
                    verticalArrangement = Arrangement.spacedBy(GroupGap),
                ) {
                    PartRow(
                        piece = line.piece,
                        detail = line.detail,
                        missing = line.missing,
                        onGrant = actions.onGrant,
                        onRemove = { actions.onRemove(index) },
                        onClick = { actions.onClick(index) },
                        modifier = if (movable) {
                            Modifier.reorderActions(reorder, id, saved, actions.onMove)
                        } else {
                            Modifier
                        },
                        handle = if (movable) {
                            { DragHandle(reorder, id, saved, actions.onMove, tag = STEP_HANDLE_TAG + id) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

/** A condition or a step: a tap changes it, × takes it away, and with a [handle] it is dragged. */
@Composable
fun ColumnScope.PartRow(
    piece: Piece,
    detail: String?,
    missing: Access?,
    onGrant: (Access) -> Unit,
    onRemove: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    handle: (@Composable () -> Unit)? = null,
) {
    val remove = stringResource(R.string.automation_remove, piece.text)
    GroupRow(
        title = piece.text,
        detail = detail,
        icon = piece.icon,
        leading = handle?.let {
            {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // The dots take the edge of the row, and are touched beyond what is seen of them.
                    Box(Modifier.width(18.dp), Alignment.Center) { Box(Modifier.requiredSize(48.dp)) { it() } }
                    RowIcon(piece.icon)
                }
            }
        },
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
        modifier = modifier,
    )
    if (missing != null) AccessRow(missing, granted = false, onGrant = onGrant)
}

/** "+ פעולה"; with [first] it is what is left to do, and stands out. */
@Composable
fun AddRow(@StringRes label: Int, first: Boolean, onClick: () -> Unit) {
    GroupRow(
        title = stringResource(label),
        plainIcon = OzerIcons.Add,
        tone = if (first) RowTone.HIGHLIGHT else RowTone.ACTION,
        strong = first,
        onClick = onClick,
    )
}

/** The name, in large letters without a frame; without one, [hint] stands for it. */
@Composable
fun NameField(name: String, hint: String, onName: (String) -> Unit, modifier: Modifier = Modifier) {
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
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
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

/**
 * "ניסיון", at the top of a page that is not saved as it is: runs what is on it. Beside a title it is only its [icon],
 * since on a small phone there is no room for its word too.
 */
@Composable
fun TryButton(onClick: () -> Unit, enabled: Boolean, icon: Boolean = false) {
    val label = stringResource(R.string.action_edit_try)
    if (icon) {
        IconButton(onClick = onClick, enabled = enabled) { Icon(painterResource(OzerIcons.Run), label) }
    } else {
        TextButton(onClick = onClick, enabled = enabled) { Text(label) }
    }
}

/**
 * Says that a part of the page was removed, by its [words], with "ביטול" that puts it back: nothing asked before it.
 * Null, once something else was changed, takes that away.
 */
@Composable
fun RemovedMessage(words: String?, snackbar: SnackbarHostState, onPutBack: () -> Unit, onGone: () -> Unit) {
    val text = stringResource(R.string.automation_removed, words.orEmpty())
    val undo = stringResource(R.string.action_undo)
    LaunchedEffect(words) {
        if (words == null) return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showSnackbar(text, undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) onPutBack() else onGone()
    }
}

/** "הרצה עכשיו", at the top of a page that is as it was saved. */
@Composable
fun RunNowButton(onClick: () -> Unit) {
    // Beside its words in a large font there is no room for the name of the screen.
    if (isLargeFont) {
        FilledTonalIconButton(onClick) {
            Icon(painterResource(OzerIcons.Run), stringResource(R.string.automation_run_now))
        }
        return
    }
    FilledTonalButton(onClick = onClick, contentPadding = PaddingValues(start = 12.dp, end = 18.dp)) {
        Icon(painterResource(OzerIcons.Run), contentDescription = null, Modifier.size(20.dp))
        Text(stringResource(R.string.automation_run_now), Modifier.padding(start = 6.dp))
    }
}

/** One line of "⋮". */
class PageMenuItem(@param:StringRes val label: Int, @param:DrawableRes val icon: Int, val onClick: () -> Unit)

/** "⋮" at the top of the page of something that was saved. */
@Composable
fun PageMenu(items: List<PageMenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(OzerIcons.More, stringResource(R.string.automations_more), { open = true })
        OzerMenu(open = open, onDismiss = { open = false }) {
            for (item in items) {
                MenuItem(stringResource(item.label), item.icon) {
                    open = false
                    item.onClick()
                }
            }
        }
    }
}

/** What can be done with one part: [first], another one in its place, and taking it away. */
@Composable
fun PartMenu(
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

/** "ניסיון עכשיו", in the panel of a step. */
@Composable
fun TryRow(onClick: () -> Unit) {
    GroupRow(title = stringResource(R.string.automation_try), icon = OzerIcons.Run, onClick = onClick)
}

/**
 * Leaving with changes that were not saved: [title] and [body] ask whether to save them. What is not whole yet cannot
 * be saved ([onSave] is null), and it only asks whether to stay.
 */
@Composable
fun PageLeaveDialog(
    @StringRes title: Int,
    @StringRes body: Int,
    onSave: (() -> Unit)?,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val whole = onSave != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (whole) title else R.string.page_leave_title)) },
        text = { Text(stringResource(if (whole) body else R.string.page_leave_body)) },
        confirmButton = {
            TextButton(onClick = onSave ?: onDismiss) {
                Text(stringResource(if (whole) R.string.action_save else R.string.page_leave_stay))
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard) {
                Text(stringResource(if (whole) R.string.automation_leave_discard else R.string.page_leave_go))
            }
        },
    )
}

/** Deleting what the page is of; [body] says what goes with it. */
@Composable
fun DeleteDialog(title: String, body: String?, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = body?.let { { Text(it) } },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
