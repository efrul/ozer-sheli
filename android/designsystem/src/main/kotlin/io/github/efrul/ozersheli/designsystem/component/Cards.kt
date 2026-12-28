package io.github.efrul.ozersheli.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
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
    /** Buttons before [actionLabel], as icons: what is new in the section is made with them. */
    tools: (@Composable () -> Unit)? = null,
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
                    // Beside a badge and "הכל" a word is not broken in the middle.
                    maxLines = if (isLargeFont) 1 else Int.MAX_VALUE,
                    autoSize = shrinkWhenLarge(MaterialTheme.typography.titleMediumEmphasized),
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
            tools?.invoke()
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
