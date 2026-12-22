package io.github.efrul.ozersheli.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/*
 * The rows of every screen (docs/design/README.md, "קבוצות ושורות"): a group is one rounded shape with thin gaps between
 * its rows, and a row has an icon in a circle, a title, a line under it and something at its end. Screens build their
 * lists from these, so that they all look the same.
 */

/** How a [GroupRow] stands out. */
enum class RowTone {
    PLAIN,

    /** The one that is next, or chosen. */
    HIGHLIGHT,

    /** Adds or opens something: its title has the primary color. */
    ACTION,

    /** Something is missing, and does not work without it. */
    ERROR,

    /** Worth knowing, and nothing is broken. */
    NOTICE,
}

/** The gap between the rows of a group. */
val GroupGap: Dp = 3.dp

/** The title of a row: close lines, so that a row of two lines stays low with large text too. */
val rowTitleStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyLarge.copy(lineHeight = 21.sp)

/** The line under a row's title. */
val rowDetailStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 17.sp)

/** Rows in one rounded shape, across the screen's width. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, inset: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (inset) OzerTheme.spacing.screen else 0.dp)
            .clip(OzerTheme.shapes.card),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
        content = content,
    )
}

/** The shape of row [index] of [count] when the rows are items of a lazy list: a [RowGroup]'s corners at its ends. */
@Composable
fun rowShape(index: Int, count: Int): Shape {
    val outer = OzerTheme.shapes.card
    val inner = CornerSize(OzerTheme.shapes.segmentInner)
    val first = index == 0
    val last = index == count - 1
    return outer.copy(
        topStart = if (first) outer.topStart else inner,
        topEnd = if (first) outer.topEnd else inner,
        bottomEnd = if (last) outer.bottomEnd else inner,
        bottomStart = if (last) outer.bottomStart else inner,
    )
}

/** The title over a group, in the primary color, with an optional [note] at the end of its line ("לא חובה"). */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier, note: String? = null, inset: Boolean = true) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (inset) OzerTheme.spacing.screen + 6.dp else 6.dp)
            .padding(top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (note != null) {
            Text(note, style = rowDetailStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The container and content colors of a row of [tone]. */
@Composable
fun rowColors(tone: RowTone): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    return when (tone) {
        RowTone.PLAIN, RowTone.ACTION -> colors.surfaceContainer to colors.onSurface
        RowTone.HIGHLIGHT -> colors.primaryContainer to colors.onPrimaryContainer
        RowTone.ERROR -> colors.errorContainer to colors.onErrorContainer
        RowTone.NOTICE -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
}

/** The round icon at the start of a row, in the colors of its [tone]; [faded] is for something turned off. */
@Composable
fun RowIcon(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tone: RowTone = RowTone.PLAIN,
    faded: Boolean = false,
    size: Dp = 40.dp,
) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when {
        faded -> colors.surfaceContainerHighest to colors.onSurfaceVariant
        tone == RowTone.HIGHLIGHT -> colors.primary to colors.onPrimary
        tone == RowTone.NOTICE -> colors.tertiary to colors.onTertiary
        tone == RowTone.ERROR -> colors.error to colors.onError
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    IconContainer(
        icon = icon,
        modifier = modifier,
        size = size,
        iconSize = size * ICON_SHARE,
        shape = CircleShape,
        containerColor = container,
        contentColor = content,
    )
}

private const val ICON_SHARE = 0.54f

/** The button of a row that is a button as a whole ("אישור"): a filled pill in the row's own colors, turned over. */
@Composable
fun RowButton(text: String, tone: RowTone, modifier: Modifier = Modifier) {
    val (container, content) = rowColors(tone)
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = container,
        maxLines = 1,
        modifier = modifier
            .background(content, CircleShape)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

/**
 * A row of a [RowGroup]: [icon] (in a circle, or [plainIcon] as it is, or anything as [leading]), [title], [detail]
 * under it, and at its end a short [value], an icon or a button as [trailing]. [titleNote] goes on after the title in
 * smaller letters, and [faded] is for what has passed or is off. The whole row is the button when [onClick] is set.
 */
@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    titleNote: String? = null,
    detail: String? = null,
    @DrawableRes icon: Int? = null,
    @DrawableRes plainIcon: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    value: String? = null,
    @DrawableRes trailingIcon: Int? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    tone: RowTone = RowTone.PLAIN,
    strong: Boolean = false,
    faded: Boolean = false,
    detailColor: Color = Color.Unspecified,
    titleMaxLines: Int = Int.MAX_VALUE,
    onClick: (() -> Unit)? = null,
) {
    val (container, content) = rowColors(tone)
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(OzerTheme.shapes.segmentInner)
    val quiet = if (tone == RowTone.PLAIN || tone == RowTone.ACTION) colors.onSurfaceVariant else content
    val body: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when {
                leading != null -> leading()

                icon != null -> RowIcon(icon, tone = tone, faded = faded)

                plainIcon != null -> Box(Modifier.size(width = 40.dp, height = 24.dp), Alignment.Center) {
                    Icon(
                        painterResource(plainIcon),
                        contentDescription = null,
                        tint = if (tone == RowTone.ACTION) colors.primary else quiet,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = noted(title, titleNote, quiet),
                    style = rowTitleStyle.copy(
                        fontWeight = when {
                            strong -> FontWeight.SemiBold
                            tone == RowTone.ACTION -> FontWeight.Medium
                            else -> null
                        },
                    ),
                    color = when {
                        tone == RowTone.ACTION -> colors.primary
                        faded -> quiet
                        else -> content
                    },
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        style = rowDetailStyle,
                        color = if (detailColor != Color.Unspecified) detailColor else quiet,
                    )
                }
            }
            if (value != null) Text(value, style = rowDetailStyle, color = quiet, maxLines = 1)
            if (trailingIcon != null) {
                Icon(
                    painterResource(trailingIcon),
                    contentDescription = null,
                    tint = quiet,
                    modifier = Modifier.size(21.dp),
                )
            }
            trailing?.invoke(this)
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = container,
            contentColor = content,
            modifier = modifier
                .fillMaxWidth()
                .semantics { role = Role.Button },
            content = body,
        )
    } else {
        Surface(
            shape = shape,
            color = container,
            contentColor = content,
            modifier = modifier.fillMaxWidth(),
            content = body,
        )
    }
}

/** [title] with [note] after it, smaller and in [color]. */
@Composable
private fun noted(title: String, note: String?, color: Color): AnnotatedString = buildAnnotatedString {
    append(title)
    if (note == null) return@buildAnnotatedString
    append("  ")
    withStyle(rowDetailStyle.toSpanStyle().copy(color = color, fontWeight = FontWeight.Normal)) { append(note) }
}

/** A row that a switch at its end turns on and off, by a tap anywhere on it. */
@Composable
fun GroupSwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    @DrawableRes icon: Int? = null,
    @DrawableRes plainIcon: Int? = null,
    enabled: Boolean = true,
) {
    GroupRow(
        title = title,
        detail = detail,
        icon = icon,
        plainIcon = plainIcon,
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onChange,
        ),
        trailing = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/**
 * A row that opens something, with a switch behind a thin line at its end that turns it on and off: two targets, as in
 * Android's own settings. [label] names the switch for TalkBack.
 */
@Composable
fun GroupSplitRow(
    title: String,
    checked: Boolean,
    label: String,
    onClick: () -> Unit,
    onChange: (Boolean) -> Unit,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tone: RowTone = RowTone.PLAIN,
    lines: @Composable ColumnScope.() -> Unit,
) {
    val (container, content) = rowColors(tone)
    Surface(
        shape = RoundedCornerShape(OzerTheme.shapes.segmentInner),
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = onClick,
                color = Color.Transparent,
                contentColor = content,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RowIcon(icon, tone = tone, faded = !checked)
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            style = rowTitleStyle.copy(
                                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (checked) content else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        lines()
                    }
                }
            }
            Box(
                Modifier
                    .padding(vertical = 14.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(content.copy(alpha = 0.22f)),
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                    .semantics { contentDescription = label }
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Switch(checked = checked, onCheckedChange = null)
            }
        }
    }
}

/**
 * A filter over a list: filled with the primary color when chosen, with an optional [icon], or a [dot] of the color it
 * stands for, before its name, and a [count] after it.
 */
@Composable
fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    @DrawableRes icon: Int? = null,
    dot: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = OzerTheme.shapes.chip,
        color = if (selected) colors.primary else colors.surfaceContainer,
        contentColor = if (selected) colors.onPrimary else colors.onSurface,
        modifier = modifier.semantics {
            role = Role.Tab
            this.selected = selected
        },
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 42.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            if (dot != null) {
                Box(
                    Modifier
                        .size(18.dp)
                        .background(dot, CircleShape)
                        .border(1.dp, colors.outlineVariant, CircleShape),
                )
            }
            Text(label, style = rowTitleStyle.copy(fontSize = 15.sp), maxLines = 1)
            if (count != null) Text(count.toString(), style = rowDetailStyle, maxLines = 1)
        }
    }
}

/**
 * [FilterPill]s in a line that scrolls. The line moves to have the one at [chosen] in its middle, as Material's
 * scrollable tabs do: it may have been chosen by a swipe between the pages under the pills.
 */
@Composable
fun PillRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    chosen: Int? = null,
    content: LazyListScope.() -> Unit,
) {
    if (chosen != null) LaunchedEffect(state, chosen) { state.animateToMiddle(chosen) }
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        state = state,
        contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

private suspend fun LazyListState.animateToMiddle(index: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) animateScrollToItem(index)
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val middle = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
    animateScrollBy((item.offset + item.size / 2 - middle).toFloat())
}

/**
 * The search of a screen: a pill to type in, with a button that clears it, and [trailing] in its place while there is
 * nothing to clear (a microphone).
 */
@Composable
fun SearchPill(
    query: String,
    onQuery: (String) -> Unit,
    placeholder: String,
    clearLabel: String,
    modifier: Modifier = Modifier,
    height: Dp = 52.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = rowTitleStyle.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier.semantics { contentDescription = placeholder },
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .background(colors.surfaceContainerHigh, CircleShape)
                    .padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(painterResource(OzerIcons.Search), contentDescription = null, tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            placeholder,
                            style = rowTitleStyle,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(painterResource(OzerIcons.Close), contentDescription = clearLabel)
                    }
                } else {
                    trailing?.invoke()
                }
            }
        },
    )
}

/** Something to pick from in a sheet: an icon and a name on a tile. */
class PickTile(@DrawableRes val icon: Int, val label: String, val onClick: () -> Unit)

/** [tiles], two in a line. */
@Composable
fun TileGrid(tiles: List<PickTile>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { tile ->
                    Surface(
                        onClick = tile.onClick,
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 58.dp)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                painterResource(tile.icon),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(tile.label, style = rowTitleStyle.copy(lineHeight = 19.sp))
                        }
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** A short count or state in a tonal pill. */
@Composable
fun SmallPill(text: String, modifier: Modifier = Modifier, container: Color, content: Color) {
    Text(
        text = text,
        style = rowDetailStyle,
        color = content,
        modifier = modifier
            .background(container, CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}
