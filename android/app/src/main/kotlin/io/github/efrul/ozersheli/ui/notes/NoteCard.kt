package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.asShown
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon

/**
 * A note in its tint (the tint follows the style preset), for the dashboard grid and the notes screen: its title, which a
 * pin follows when it is pinned, and its text. A list shows a few of its [items], the checked ones under the others
 * ([rememberCardRows]); with [onCheck] a tap on a box changes its check, and [onAdd] is "+" beside its title. At the end
 * come its [reminder] ("מחר 17:30") and its [labels]. A long press is [onPick]; while cards are being chosen, [chosen] says whether this one is.
 */
@Composable
fun NoteCard(
    note: Note,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = 8,
    items: List<NoteItem> = emptyList(),
    labels: List<String> = emptyList(),
    reminder: String? = null,
    chosen: Boolean? = null,
    onPick: (() -> Unit)? = null,
    onCheck: ((NoteItem) -> Unit)? = null,
    onAdd: (() -> Unit)? = null,
) {
    val tint = OzerTheme.noteTint(note.color)
    val deeper = remember(tint) { OzerColors.chosen(tint) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.note,
        color = if (chosen == true) deeper else tint.container,
        contentColor = tint.content,
    ) {
        Box(
            Modifier
                .cardTap(
                    role = if (chosen == null) Role.Button else Role.Checkbox,
                    pickLabel = stringResource(R.string.notes_pick),
                    onPick = onPick,
                    onClick = onClick,
                )
                .semantics { if (chosen != null) toggleableState = ToggleableState(chosen) },
        ) {
            val title: (@Composable () -> Unit)? = if (note.checklist && onAdd != null) {
                { ListTitle(note, reminder, onAdd.takeIf { chosen == null }) }
            } else {
                null
            }
            NoteCardContent(note, maxLines, labels, reminder, title) {
                val shown = rememberCardRows(items, most = maxLines.coerceAtMost(CARD_ROWS))
                if (onCheck == null) {
                    shown.forEach { SmallRow(it, Modifier.padding(horizontal = SIDE)) }
                } else {
                    Column {
                        shown.forEach { item ->
                            val check = { onCheck(item) }.takeIf { chosen == null }
                            CardRow(ItemQuantity.inline(item), item.done, check, onPick)
                        }
                    }
                }
                val more = items.count { !it.done } - shown.count { !it.done }
                val checked = items.size - shown.size
                val end = Modifier.padding(horizontal = SIDE)
                when {
                    items.isEmpty() -> Text(stringResource(R.string.list_empty_title), end, style = rowDetailStyle)

                    more > 0 -> MoreRows(more, end)

                    // Nothing is left to do here, and still the card does not show all that there is.
                    checked > 0 -> Text(
                        pluralStringResource(R.plurals.note_more_checked, checked, checked),
                        end,
                        style = rowDetailStyle,
                    )
                }
            }
            if (chosen == true) ChosenMark(Modifier.align(Alignment.TopEnd))
        }
    }
}

/** A tap on a card or on a part of it, where a long press is [onPick] as on all of it. */
internal fun Modifier.cardTap(role: Role, pickLabel: String, onPick: (() -> Unit)?, onClick: () -> Unit) =
    combinedClickable(
        role = role,
        onLongClickLabel = pickLabel.takeIf { onPick != null },
        onLongClick = onPick,
        onClick = onClick,
    )

/**
 * Those of the [rows] of a list that its card shows, at [most] so many: the open ones, and under them those that are
 * checked. They are the same ones for as long as the card is there and nothing is added or taken away, so a row that is
 * checked goes under the others, and does not leave its place to one that was not seen.
 */
@Composable
internal fun rememberCardRows(rows: List<NoteItem>, most: Int): List<NoteItem> {
    val sorted = rows.asShown()
    val shown = remember(rows.mapTo(HashSet()) { it.id }, most) { sorted.take(most).mapTo(HashSet()) { it.id } }
    return sorted.filter { it.id in shown }
}

/**
 * A row of a list in its card. Only its box is [onCheck]; the rest of it is the card, which opens.
 * Without [onCheck], while cards are being chosen, the box is only seen.
 */
@Composable
internal fun CardRow(text: String, done: Boolean, onCheck: (() -> Unit)?, onPick: (() -> Unit)?) {
    val tap = if (onCheck == null) {
        Modifier
    } else {
        Modifier
            .clip(CircleShape)
            .cardTap(Role.Checkbox, stringResource(R.string.notes_pick), onPick, onCheck)
            .semantics {
                contentDescription = text
                toggleableState = ToggleableState(done)
            }
    }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(tap.size(48.dp), Alignment.Center) {
            Icon(
                painter = painterResource(if (done) OzerIcons.CheckBox else OzerIcons.CheckBoxBlank),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = text,
            style = rowTitleStyle.copy(
                fontSize = 15.sp,
                lineHeight = 19.sp,
                textDirection = TextDirection.Content,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            ),
            // Half a small screen at a large font holds a word a line: "להחליף / נורה / במטבח".
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(end = 13.dp, top = 4.dp, bottom = 4.dp)
                .alpha(if (done) 0.65f else 1f),
        )
    }
}

/** "ועוד 3" after the rows, for the open ones that are not among them. */
@Composable
internal fun MoreRows(count: Int, modifier: Modifier = Modifier) =
    Text(stringResource(R.string.note_more_items, count), style = rowDetailStyle, modifier = modifier)

/** "✓" in the corner of a card that is chosen among others. */
@Composable
internal fun ChosenMark(modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(OzerIcons.CheckCircle),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(8.dp)
            // The check is cut out of the circle, and the card would be seen through it.
            .background(MaterialTheme.colorScheme.onPrimary, CircleShape)
            .size(24.dp),
    )
}

/** The title of [note], and after it the pin when it is pinned, and the bell of a [reminder] whose time is not shown. */
@Composable
private fun CardTitle(note: Note, reminder: String?, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (note.title.isNotBlank()) {
            Text(
                text = note.title,
                style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (note.pinned) CardIcon(OzerIcons.PinFilled, stringResource(R.string.note_pinned))
        if (note.reminderId != null && reminder == null) {
            CardIcon(OzerIcons.Reminder, stringResource(R.string.note_has_reminder))
        }
    }
}

/** The title of a list, and "+", which opens it to add to it; while there is no [onAdd], its room stays. */
@Composable
private fun ListTitle(note: Note, reminder: String?, onAdd: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = SIDE, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CardTitle(note, reminder, Modifier.weight(1f))
        if (onAdd != null) {
            val name = note.title.ifBlank { stringResource(R.string.note_unnamed_list) }
            ActionIcon(OzerIcons.Add, stringResource(R.string.list_card_add, name), onAdd)
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
}

/** The [rows] of a list come to the sides of the card, so that a tap on them does too. */
@Composable
private fun NoteCardContent(
    note: Note,
    maxLines: Int,
    labels: List<String>,
    reminder: String?,
    title: (@Composable () -> Unit)?,
    rows: @Composable () -> Unit,
) {
    val side = Modifier.padding(horizontal = SIDE)
    // "+" beside the title of a list has room of its own around it.
    val top = if (title == null) 13.dp else 4.dp
    Column(Modifier.padding(top = top, bottom = 13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (title != null) {
            title()
        } else if (note.title.isNotBlank() || note.pinned) {
            CardTitle(note, reminder, side)
        }
        if (note.body.isNotBlank()) {
            Text(
                text = note.body,
                style = bodyStyle.copy(textDirection = TextDirection.Content),
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = side,
            )
        }
        if (note.checklist) rows()
        if (reminder != null || labels.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = side.padding(top = 4.dp),
            ) {
                if (reminder != null) {
                    CardMark(OzerIcons.Reminder, reminder, stringResource(R.string.note_has_reminder))
                }
                labels.forEach { CardMark(OzerIcons.Label, it) }
            }
        }
    }
}

/** A row of a checklist where nothing is checked, as on the dashboard and in the trash. */
@Composable
private fun SmallRow(item: NoteItem, modifier: Modifier = Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.padding(top = 2.dp)) {
        CardIcon(
            icon = if (item.done) OzerIcons.CheckBox else OzerIcons.CheckBoxBlank,
            description = stringResource(if (item.done) R.string.note_item_done else R.string.note_item_open),
        )
        Text(
            text = ItemQuantity.inline(item),
            style = bodyStyle.copy(
                textDirection = TextDirection.Content,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alpha(if (item.done) 0.65f else 1f),
        )
    }
}

private val bodyStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp)

@Composable
private fun CardIcon(@DrawableRes icon: Int, description: String?) {
    Icon(
        painter = painterResource(icon),
        contentDescription = description,
        modifier = Modifier
            .padding(top = 2.dp)
            .size(18.dp),
    )
}

/** A small line at the end of a card: its reminder's time, or a label. */
@Composable
private fun CardMark(@DrawableRes icon: Int, text: String, description: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(16.dp))
        Text(text, style = rowDetailStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How many rows of a list a card shows; the rest are "ועוד 3". */
internal const val CARD_ROWS = 5

private val SIDE = 15.dp

/** The Hebrew name of a note color ([NotesUiState.NOTE_COLORS]), for TalkBack and the filter chips. */
@StringRes
fun noteColorName(id: String?): Int = when (id) {
    "primary" -> R.string.note_color_primary
    "secondary" -> R.string.note_color_secondary
    "tertiary" -> R.string.note_color_tertiary
    "red" -> R.string.note_color_red
    "orange" -> R.string.note_color_orange
    "yellow" -> R.string.note_color_yellow
    "green" -> R.string.note_color_green
    "teal" -> R.string.note_color_teal
    "blue" -> R.string.note_color_blue
    "purple" -> R.string.note_color_purple
    "pink" -> R.string.note_color_pink
    else -> R.string.note_color_neutral
}
