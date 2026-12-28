package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.FloatingColors
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.DictateTool
import io.github.efrul.ozersheli.ui.common.FloatingTools
import io.github.efrul.ozersheli.ui.common.Tool

/** The one bar of tools, over the end of the note. */
@Composable
internal fun NoteTools(
    colors: FloatingColors,
    palette: Boolean,
    listening: Boolean,
    onChecklist: () -> Unit,
    onPalette: () -> Unit,
    onLabel: () -> Unit,
    onDictate: (() -> Unit)?,
) {
    FloatingTools(colors = colors) {
        Tool(OzerIcons.Checklist, stringResource(R.string.note_checklist_on), null, onChecklist)
        Tool(OzerIcons.Palette, stringResource(R.string.note_color_tool), palette, onPalette)
        Tool(OzerIcons.Label, stringResource(R.string.note_labels), null, onLabel)
        if (onDictate != null) DictateTool(listening, onDictate)
    }
}

/**
 * The tools of a list, over its end: setting quantities, choosing several rows, writing in the rows and the microphone,
 * and beside them "+", which goes to the row that adds. The color and the labels are in the bar where the screen is wide
 * enough for them, and always in the menu.
 */
@Composable
internal fun ListTools(
    draft: NoteDraft,
    ui: RowsState,
    colors: FloatingColors,
    palette: Boolean,
    listening: Boolean,
    onWrite: () -> Unit,
    onPalette: () -> Unit,
    onLabel: () -> Unit,
    onDictate: (() -> Unit)?,
) {
    val rows = draft.items.isNotEmpty()
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val wide = maxWidth
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (rows || onDictate != null) {
                FloatingTools(colors = colors) {
                    if (draft.open.isNotEmpty()) {
                        Tool(
                            icon = OzerIcons.Quantity,
                            label = stringResource(R.string.list_tool_quantity),
                            on = ui.counting,
                            onClick = { ui.counting = !ui.counting },
                        )
                    }
                    if (rows) {
                        Tool(
                            icon = OzerIcons.SelectSeveral,
                            label = stringResource(R.string.list_tool_select),
                            on = null,
                            onClick = { ui.selection.start() },
                        )
                        Tool(OzerIcons.Edit, stringResource(R.string.list_tool_write), null, onWrite)
                    }
                    if (wide >= ROOM_FOR_COLOR) {
                        Tool(OzerIcons.Palette, stringResource(R.string.note_color_tool), palette, onPalette)
                    }
                    if (wide >= ROOM_FOR_LABELS) {
                        Tool(OzerIcons.Label, stringResource(R.string.note_labels), null, onLabel)
                    }
                    if (onDictate != null) DictateTool(listening, onDictate)
                }
            }
            FloatingActionButton(
                onClick = { ui.adding = true },
                shape = RoundedCornerShape(18.dp),
                containerColor = colors.chosen,
                contentColor = colors.onChosen,
            ) {
                Icon(painterResource(OzerIcons.Add), contentDescription = stringResource(R.string.list_add_item))
            }
        }
    }
}

/** Four tools and "+" fit in the narrowest screens; with this much there is room for one more, and for two. */
private val ROOM_FOR_COLOR = 346.dp
private val ROOM_FOR_LABELS = 399.dp

/** What is done to the [chosen] rows: checking or unchecking them, changing the only one, moving, removing. */
@Composable
internal fun ChosenRowTools(
    chosen: List<NoteItem>,
    colors: FloatingColors,
    onCheck: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
) {
    val any = chosen.isNotEmpty()
    val uncheck = any && chosen.all { it.done }
    FloatingTools(colors = colors) {
        Tool(
            icon = if (uncheck) OzerIcons.ClearDone else OzerIcons.CheckBox,
            label = stringResource(if (uncheck) R.string.list_uncheck else R.string.list_check),
            on = null,
            onClick = { onCheck(!uncheck) },
            enabled = any,
        )
        Tool(OzerIcons.Edit, stringResource(R.string.list_item_edit), null, onEdit, enabled = chosen.size == 1)
        Tool(OzerIcons.MoveToList, stringResource(R.string.list_move), null, onMove, enabled = any)
        Tool(OzerIcons.Delete, stringResource(R.string.action_delete), null, onRemove, enabled = any)
    }
}

/** What can be done with a note in the trash. */
@Composable
internal fun TrashedNoteTools(colors: FloatingColors, onTakeOut: () -> Unit, onDelete: () -> Unit) {
    FloatingTools(colors = colors) {
        WordTool(OzerIcons.TakeOut, stringResource(R.string.notes_take_out), onTakeOut)
        WordTool(OzerIcons.DeleteForever, stringResource(R.string.notes_delete_forever), onDelete)
    }
}

/** A tool with its name beside its icon, where there are only a few. */
@Composable
private fun WordTool(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** The note colors, one tap each, over the tools; the last is the neutral one. [selected] are those of the notes. */
@Composable
internal fun ColorTray(selected: Collection<String?>, colors: FloatingColors, onSelect: (String?) -> Unit) {
    val tints = OzerTheme.noteTints
    val neutral = tints.last().id
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = colors.container,
        contentColor = colors.content,
        shadowElevation = 3.dp,
    ) {
        FlowRow(
            maxItemsInEachRow = COLORS_IN_ROW,
            modifier = Modifier.padding(8.dp),
        ) {
            tints.forEach { tint ->
                val isSelected = selected.isNotEmpty() && selected.all { (it ?: neutral) == tint.id }
                // "צבע: צהוב", not the color's id (TalkBack read "צבע: yellow").
                val label = stringResource(R.string.note_color, stringResource(noteColorName(tint.id)))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onSelect(tint.id.takeIf { it != neutral }) }
                        .semantics {
                            this.selected = isSelected
                            contentDescription = label
                            role = Role.RadioButton
                        }
                        .padding(4.dp)
                        .background(tint.container, CircleShape)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) tint.content else tint.content.copy(alpha = 0.25f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            painter = painterResource(OzerIcons.Check),
                            contentDescription = null,
                            tint = tint.content,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

private const val COLORS_IN_ROW = 6
