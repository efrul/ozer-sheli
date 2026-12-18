package io.github.efrul.ozersheli.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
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
 * `surfaceContainerLow` card; otherwise the content draws its own containers (tiles, notes).
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = stringResource(R.string.ds_section_all),
    onAction: (() -> Unit)? = null,
    container: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    /** An (i) beside the title that explains the section, with [infoLabel] for screen readers. */
    onInfo: (() -> Unit)? = null,
    infoLabel: String? = null,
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f, fill = onInfo == null)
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
                Spacer(Modifier.weight(1f))
            }
            if (onAction != null && actionLabel != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        painter = painterResource(OzerIcons.Forward),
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
 * A result card (ADR-0010: cards, not chat bubbles): optional interpretation chip ("תזכורת · מחר 08:00 · לקנות
 * חלב"), icon, title, the other parts of a long answer as [lines] (one part a line, so it does not read as one block),
 * body, extra [content] (options, items) and [actions]. Announced politely to TalkBack.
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
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val (iconContainer, iconContent) = when (tone) {
        ResultTone.SUCCESS -> colors.primaryContainer to colors.onPrimaryContainer
        ResultTone.QUESTION -> colors.tertiaryContainer to colors.onTertiaryContainer
        ResultTone.INFO -> colors.secondaryContainer to colors.onSecondaryContainer
        ResultTone.PROBLEM -> colors.errorContainer to colors.onErrorContainer
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = OzerTheme.shapes.cardLarge,
        // The card floats over any app (or the dashboard), so it is lifted by tone in dark themes and by a shadow in
        // light ones, like the command bar under it.
        color = colors.surfaceContainerHigh,
        shadowElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (interpretation != null) {
                Surface(
                    shape = OzerTheme.shapes.chip,
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(painterResource(OzerIcons.Sparkle), contentDescription = null, Modifier.size(18.dp))
                        Text(interpretation, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Row(
                // Beside a long answer the icon stays by its title, at the top.
                verticalAlignment = if (lines.isEmpty()) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconContainer(
                    icon = icon,
                    size = 48.dp,
                    iconSize = 24.dp,
                    shape = if (tone == ResultTone.SUCCESS) DoneShape else RoundedCornerShape(percent = 50),
                    containerColor = iconContainer,
                    contentColor = iconContent,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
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
            if (actions != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
                }
            }
        }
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
