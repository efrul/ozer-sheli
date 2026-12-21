package io.github.efrul.ozersheli.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.DoneShape
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * A chip in a [SuggestionChipsRow]. [key] identifies it to the caller. [hint], when set, explains why the chip is
 * suggested, on long press ("למה זה מוצע?").
 */
@Immutable
data class ChipItem(
    val label: String,
    @DrawableRes val icon: Int? = null,
    val key: String = label,
    val hint: String? = null,
)

/**
 * A horizontal row of suggestion chips (above the command bar, follow-ups under a result).
 * Elevated chips sit on content; [tonal] chips sit inside a card.
 */
@Composable
fun SuggestionChipsRow(
    items: List<ChipItem>,
    onClick: (ChipItem) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    tonal: Boolean = false,
) {
    LazyRow(
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items, key = { it.key }) { item ->
            val hint = item.hint
            if (hint == null) {
                OzerSuggestionChip(item, onClick, tonal)
            } else {
                WhySuggestedTooltip(explanation = hint) { OzerSuggestionChip(item, onClick, tonal) }
            }
        }
    }
}

@Composable
private fun OzerSuggestionChip(item: ChipItem, onClick: (ChipItem) -> Unit, tonal: Boolean) {
    val colors = MaterialTheme.colorScheme
    SuggestionChip(
        onClick = { onClick(item) },
        label = { Text(item.label, style = MaterialTheme.typography.labelLarge) },
        icon = item.icon?.let { res ->
            {
                Icon(
                    painter = painterResource(res),
                    contentDescription = null,
                    modifier = Modifier.size(SuggestionChipDefaults.IconSize),
                )
            }
        },
        shape = OzerTheme.shapes.chip,
        colors = SuggestionChipDefaults.suggestionChipColors(
            containerColor = if (tonal) colors.secondaryContainer else colors.surfaceContainerLow,
            labelColor = if (tonal) colors.onSecondaryContainer else colors.onSurface,
            iconContentColor = if (tonal) colors.onSecondaryContainer else colors.primary,
        ),
        border = null,
        elevation = if (tonal) null else SuggestionChipDefaults.elevatedSuggestionChipElevation(),
    )
}

/** An icon in a tonal container whose shape follows the shape family (circle, M3E polygon, rounded square). */
@Composable
fun IconContainer(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    index: Int = 0,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    shape: Shape = OzerTheme.shapes.iconContainer(index),
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * A dashboard section: a header ("הבא בתור" … "הכל ←") and its content. With [container] the content sits in a
 * `surfaceContainerLow` card; otherwise the content draws its own containers (tiles, notes). A [badge] is a short count
 * in a tonal pill after the title ("3 פעילות").
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = stringResource(R.string.ds_section_all),
    onAction: (() -> Unit)? = null,
    /** The icon after [actionLabel]: an arrow for "הכל", a pencil for "עריכה". */
    @DrawableRes actionIcon: Int = OzerIcons.Forward,
    container: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    /** An (i) beside the title that explains the section, with [infoLabel] for screen readers. */
    onInfo: (() -> Unit)? = null,
    infoLabel: String? = null,
    badge: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = OzerTheme.spacing
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = spacing.screen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The title with what sits beside it, so that "הכל" stays at the end however short they are.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .semantics { heading() },
                )
                if (onInfo != null) {
                    IconButton(onClick = onInfo) {
                        Icon(
                            painter = painterResource(OzerIcons.Info),
                            contentDescription = infoLabel,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (badge != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            if (onAction != null && actionLabel != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        painter = painterResource(actionIcon),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (container) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.screen),
                shape = OzerTheme.shapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.padding(contentPadding), content = content)
            }
        } else {
            Column(Modifier.padding(contentPadding), content = content)
        }
    }
}

/** Visual tone of a result: success morphs the icon container into a "done" shape; nothing turns the screen red. */
enum class ResultTone { SUCCESS, QUESTION, INFO, PROBLEM }

/**
 * A result card (ADR-0010: cards, not chat bubbles), from the top:
 * - the [request] that was heard, already quoted by the caller, with [requestIcon] (a mic, or a keyboard when typed);
 * - the interpretation chip ("תזכורת · מחר 08:00 · לקנות חלב") with the tool's [icon]; with [onInterpretation] it ends
 *   in a pencil and a tap edits the request;
 * - a done check (success) or the tool's icon (other tones), the title in bold without its closing period, the other
 *   parts of a long answer as [lines] (one part a line), and the body;
 * - extra [content] (options, items), and [actions], which fill the card's width;
 * - a [footer], such as follow-up chips.
 *
 * A card taller than the room it gets scrolls in its middle (the use review, U5): the request stays on top, and the
 * actions and the footer at the bottom. The text fades out at an edge it goes on past, and [onScroll] is called when it
 * is scrolled, so a card that closes by itself does not close on its reader. The card needs a limit to its height.
 *
 * With [onDismiss] the card is a sheet: a handle on top, and a drag down closes it ([DragToDismiss]). With [onExpand]
 * (the assistant window), a drag up or a tap on the handle opens the app. Announced politely to TalkBack.
 */
@Composable
fun ResultCard(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    lines: List<String> = emptyList(),
    @DrawableRes icon: Int = OzerIcons.Sparkle,
    tone: ResultTone = ResultTone.SUCCESS,
    interpretation: String? = null,
    request: String? = null,
    @DrawableRes requestIcon: Int = OzerIcons.Mic,
    onInterpretation: (() -> Unit)? = null,
    interpretationLabel: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    onExpand: (() -> Unit)? = null,
    onScroll: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    // A success shows a check in a full primary cookie (README §9); the tool's icon moves to the interpretation chip.
    val success = tone == ResultTone.SUCCESS
    val (iconContainer, iconContent) = when (tone) {
        ResultTone.SUCCESS -> colors.primary to colors.onPrimary
        ResultTone.QUESTION -> colors.tertiaryContainer to colors.onTertiaryContainer
        ResultTone.INFO -> colors.secondaryContainer to colors.onSecondaryContainer
        ResultTone.PROBLEM -> colors.errorContainer to colors.onErrorContainer
    }
    DragToDismiss(onDismiss = onDismiss, onExpand = onExpand, modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = OzerTheme.shapes.cardLarge,
            // The card floats over any app (or the dashboard), so it is lifted by tone in dark themes and by a shadow
            // in light ones, like the command bar under it.
            color = colors.surfaceContainerHigh,
            shadowElevation = 3.dp,
        ) {
            ResultCardContent(
                title, body, lines, icon, success, iconContainer, iconContent, interpretation, request, requestIcon,
                onInterpretation, interpretationLabel, actions, content, onDismiss, onExpand, footer, onScroll,
            )
        }
    }
}

@Composable
private fun ResultCardContent(
    title: String,
    body: String?,
    lines: List<String>,
    @DrawableRes icon: Int,
    success: Boolean,
    iconContainer: Color,
    iconContent: Color,
    interpretation: String?,
    request: String?,
    @DrawableRes requestIcon: Int,
    onInterpretation: (() -> Unit)?,
    interpretationLabel: String?,
    actions: (@Composable RowScope.() -> Unit)?,
    content: (@Composable ColumnScope.() -> Unit)?,
    onDismiss: (() -> Unit)?,
    onExpand: (() -> Unit)?,
    footer: (@Composable () -> Unit)?,
    onScroll: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // With a handle the card is a sheet (the design review, D25): the handle sits close to the top edge.
    val top = if (onDismiss != null) 6.dp else 16.dp
    Column(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = top),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onDismiss != null) DragHandle(onDismiss, onExpand = onExpand)
        if (!request.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(requestIcon),
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = request,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ResultCardMiddle(
            title, body, lines, icon, success, iconContainer, iconContent, interpretation, onInterpretation,
            interpretationLabel, content, onScroll, Modifier.weight(1f, fill = false),
        )
        if (actions != null) {
            // The buttons share the card's width (the design review, D7): weight(1f) each fills its share.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
        // Follow-up chips, inside the sheet (the design review, D20 and D25).
        footer?.invoke()
    }
}

/**
 * The part of the card that scrolls when the card is taller than its room: the request above it and the buttons below it
 * stay in sight.
 */
@Composable
private fun ResultCardMiddle(
    title: String,
    body: String?,
    lines: List<String>,
    @DrawableRes icon: Int,
    success: Boolean,
    iconContainer: Color,
    iconContent: Color,
    interpretation: String?,
    onInterpretation: (() -> Unit)?,
    interpretationLabel: String?,
    content: (@Composable ColumnScope.() -> Unit)?,
    onScroll: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    // The next answer starts at its top.
    val scroll = rememberSaveable(title, lines, body, saver = ScrollState.Saver) { ScrollState(0) }
    val scrolled by rememberUpdatedState(onScroll)
    LaunchedEffect(scroll) {
        // A drag on a card that fits is not a scroll: it moves the sheet.
        snapshotFlow { scroll.isScrollInProgress && (scroll.canScrollForward || scroll.canScrollBackward) }
            .collect { if (it) scrolled() }
    }
    val iconDrop = with(LocalDensity.current) { 12.dp.roundToPx() }
    Column(
        modifier = modifier
            .fadingEdges(scroll, colors.surfaceContainerHigh)
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (interpretation != null) {
            val chipModifier = if (onInterpretation != null) {
                Modifier.clickable(
                    onClickLabel = interpretationLabel,
                    role = Role.Button,
                    onClick = onInterpretation,
                )
            } else {
                Modifier
            }
            Surface(
                shape = OzerTheme.shapes.chip,
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
                modifier = Modifier
                    .clip(OzerTheme.shapes.chip)
                    .then(chipModifier),
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = painterResource(if (success) icon else OzerIcons.Sparkle),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        interpretation,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (onInterpretation != null) {
                        Icon(painterResource(OzerIcons.Edit), contentDescription = null, Modifier.size(16.dp))
                    }
                }
            }
        }
        // An answer of one long sentence ("זמני היום": all of them) is text to read, and not a title.
        val text = title.length > TITLE_MAX
        Row(
            // Beside a long answer the icon stays by its title, at the top.
            verticalAlignment = if (lines.isEmpty() && !text) CenteredNearTop(iconDrop) else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconContainer(
                icon = if (success) OzerIcons.Check else icon,
                size = 48.dp,
                iconSize = 24.dp,
                shape = if (success) DoneShape else RoundedCornerShape(percent = 50),
                containerColor = iconContainer,
                contentColor = iconContent,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val typography = MaterialTheme.typography
                val style = if (text) typography.bodyLarge else typography.titleLargeEmphasized
                Text(
                    // A title closes without a period, as headings do; "!" and "?" stay.
                    text = if (title.endsWith(".") && !title.endsWith("..")) title.dropLast(1) else title,
                    style = style.copy(textDirection = TextDirection.Content),
                    color = colors.onSurface,
                )
                if (lines.isNotEmpty()) {
                    Column(
                        modifier = Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        lines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    textDirection = TextDirection.Content,
                                ),
                                color = colors.onSurface,
                            )
                        }
                    }
                }
                if (!body.isNullOrBlank()) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
        content?.invoke(this)
    }
}

/** The longest title, in characters: four lines of a phone. */
private const val TITLE_MAX = 100

/**
 * Centered, as beside a title of a line or two, but never more than [most] pixels from the top: the icon beside a title
 * of many lines stays by its first ones.
 */
private class CenteredNearTop(private val most: Int) : Alignment.Vertical {
    override fun align(size: Int, space: Int): Int = ((space - size) / 2).coerceAtMost(most)
}

/** Fades what scrolls with [scroll] into [color], the one behind it, at an edge that it goes on past. */
private fun Modifier.fadingEdges(scroll: ScrollState, color: Color): Modifier = drawWithContent {
    drawContent()
    val edge = size.copy(height = 24.dp.toPx().coerceAtMost(size.height / 2))
    val clear = color.copy(alpha = 0f)
    if (scroll.canScrollBackward) {
        drawRect(Brush.verticalGradient(listOf(color, clear), endY = edge.height), size = edge)
    }
    if (scroll.canScrollForward) {
        val from = size.height - edge.height
        val fade = Brush.verticalGradient(listOf(clear, color), startY = from, endY = size.height)
        drawRect(fade, topLeft = Offset(0f, from), size = edge)
    }
}

/**
 * Shape of item [index] of [count] in a segmented group: large outer corners, small inner ones, 2dp gaps
 * (SegmentedListItem in M3E, docs/design/screens.md §1).
 */
@Composable
fun segmentShape(index: Int, count: Int): Shape {
    val outer = OzerTheme.shapes.segmentOuter
    val inner = OzerTheme.shapes.segmentInner
    val top = if (index == 0) outer else inner
    val bottom = if (index == count - 1) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}
