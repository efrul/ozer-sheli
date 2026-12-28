@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.isLargeFont
import io.github.efrul.ozersheli.designsystem.component.shrinkToFit
import io.github.efrul.ozersheli.designsystem.component.shrinkWhenLarge
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sign

/** Lower than Material's 64dp: on a small phone the rows need the room (docs/design/README.md §6). */
val TOP_BAR_HEIGHT = 58.dp

/** How long a screen is read before it says so ([LoadingPage]). */
private const val LOADING_AFTER_MS = 400L

/**
 * A screen whose content is still being read, with an indicator in the middle once that takes a while. Most screens are
 * ready sooner, and an indicator that is there for a moment only flashes.
 */
@Composable
fun LoadingPage(modifier: Modifier = Modifier) {
    val long by produceState(false) {
        delay(LOADING_AFTER_MS)
        value = true
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { if (long) LoadingIndicator() }
}

/**
 * What a screen says for a moment ("מחקתי. ביטול"), with corners like the app's cards and not Material's sharp ones. A
 * swipe to either side takes it away before its time.
 */
@Composable
fun OzerSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { message ->
        SwipeToDismissBox(
            state = rememberSwipeToDismissBoxState(),
            backgroundContent = {},
            onDismiss = { message.dismiss() },
        ) { Snackbar(message, shape = RoundedCornerShape(16.dp)) }
    }
}

/**
 * The title of a top bar: with a large font it shrinks to fit beside the buttons, and only then it is cut. A [crowded] bar,
 * with a wide button and one more beside the title, has too little room for it on a small phone with any font.
 */
@Composable
internal fun BarTitle(title: String, modifier: Modifier = Modifier, crowded: Boolean = false) = Text(
    title,
    modifier = modifier,
    style = barTitleStyle,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    autoSize = if (crowded) {
        shrinkToFit(barTitleStyle, BAR_TITLE_LEAST)
    } else {
        shrinkWhenLarge(barTitleStyle, BAR_TITLE_LEAST)
    },
)

private val BAR_TITLE_LEAST = 14.sp

private val barTitleStyle: TextStyle
    @Composable get() = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 26.sp)

/** The top app bar of inner screens: back (mirrored in RTL), title, actions. */
@Composable
fun OzerTopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            BarTitle(title)
        },
        modifier = modifier,
        expandedHeight = TOP_BAR_HEIGHT,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(OzerIcons.Back), contentDescription = stringResource(R.string.nav_back))
                }
            }
        },
        actions = actions,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

/** An icon button with a content description from resources. */
@Composable
fun ActionIcon(@DrawableRes icon: Int, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = description)
    }
}

/** A friendly empty state: shaped icon, title, a hint, and an optional action. */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconContainer(
            icon = icon,
            size = 72.dp,
            iconSize = 32.dp,
            index = 1,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(4.dp))
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** A small section title inside a screen ("סגנון", "דיבור"), the same as over a group of rows. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    GroupTitle(text, modifier)
}

/**
 * One choice of [options] as connected toggle buttons (M3 Expressive button group). They are equally wide while every
 * label fits; with large text on a small screen, a long label takes room from the short ones.
 */
@Composable
fun <T> ConnectedChoice(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConnectedRow(modifier) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.semantics { role = Role.RadioButton },
                contentPadding = if (isLargeFont) {
                    LARGE_FONT_PADDING
                } else {
                    ToggleButtonDefaults.contentPaddingFor(ToggleButtonDefaults.MinHeight)
                },
            ) {
                Text(label(option), maxLines = 1, autoSize = shrinkWhenLarge(LocalTextStyle.current))
            }
        }
    }
}

/** The words need the room more than the space around them does. */
private val LARGE_FONT_PADDING = PaddingValues(horizontal = 8.dp, vertical = 8.dp)

/** Fills the width with [buttons]: equal shares, or, when a button needs more than its share, what each one needs. */
@Composable
private fun ConnectedRow(modifier: Modifier = Modifier, buttons: @Composable () -> Unit) {
    Layout(buttons, modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
        val room = constraints.maxWidth - gap * (measurables.size - 1)
        val share = (room.toFloat() / measurables.size).roundToInt()
        val needs = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val spare = (room - needs.sum()) / measurables.size
        val widths = if (needs.all { it <= share }) needs.map { share } else needs.map { it + spare }
        // The pixels that do not divide go one each to the first buttons, as in a Row.
        var rest = room - widths.sum()
        val placeables = measurables.mapIndexed { index, button ->
            val width = widths[index] + rest.sign
            rest -= rest.sign
            button.measure(Constraints.fixedWidth(width.coerceAtLeast(0)))
        }
        layout(constraints.maxWidth, placeables.maxOf { it.height }) {
            var x = 0
            placeables.forEach { button ->
                button.placeRelative(x, 0)
                x += button.width + gap
            }
        }
    }
}

/**
 * A tonal banner for something missing (a permission, the default-assistant role) with one action, and optionally a
 * text button to put it off ("אחר כך"). A [warning] is about something that does not work now, and has the error
 * colors (docs/design/README.md §2).
 */
@Composable
fun NoticeCard(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String? = null,
    onDismiss: () -> Unit = {},
    warning: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.card,
        color = if (warning) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (warning) colors.onErrorContainer else colors.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                // A filled button: a tonal one would have the card's own color. At the end, as in M3 banners.
                Row(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dismissLabel != null) TextButton(onClick = onDismiss) { Text(dismissLabel) }
                    Button(
                        onClick = onAction,
                        colors = if (warning) {
                            ButtonDefaults.buttonColors(colors.onErrorContainer, colors.errorContainer)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                    ) { Text(actionLabel) }
                }
            }
        }
    }
}
