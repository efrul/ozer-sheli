package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * The menu that "+" in the command bar opens (docs/design/screens.md §2, the sketch's FAB menu): what can be created,
 * as large pill buttons stacked above the "+", at the start edge. They grow out of it one after another, the nearest
 * first. [title] names the menu for TalkBack.
 */
@Composable
fun CreateMenu(
    visible: Boolean,
    items: List<ChipItem>,
    title: String,
    onClick: (ChipItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = OzerTheme.reducedMotion
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Items grow from the edge where the "+" is.
    val origin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
    val rise = with(LocalDensity.current) { RISE.dp.roundToPx() }
    // The items animate on their own (animateEnterExit); the menu itself just waits for them.
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = ExitTransition.None,
    ) {
        Column(
            modifier = Modifier.semantics { paneTitle = title },
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            items.forEachIndexed { index, item ->
                // The last item is the nearest to the "+", so it comes first.
                val order = items.lastIndex - index
                val delay = if (reduced) 0 else order * STAGGER_MS
                val enter = if (reduced) {
                    fadeIn(tween(FADE_MS))
                } else {
                    fadeIn(tween(FADE_MS, delay)) +
                        scaleIn(tween(GROW_MS, delay), initialScale = 0.6f, transformOrigin = origin) +
                        slideInVertically(tween(GROW_MS, delay)) { rise }
                }
                val exit = if (reduced) {
                    fadeOut(tween(FADE_MS))
                } else {
                    fadeOut(tween(FADE_MS)) + scaleOut(tween(FADE_MS), targetScale = 0.8f, transformOrigin = origin)
                }
                CreateMenuItem(
                    item = item,
                    onClick = { onClick(item) },
                    modifier = Modifier.animateEnterExit(enter = enter, exit = exit),
                )
            }
        }
    }
}

/** One pill of the menu, as the M3 Expressive FAB menu draws its items: primary container, 56dp high. */
@Composable
private fun CreateMenuItem(item: ChipItem, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 24.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item.icon?.let { Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(24.dp)) }
            Text(item.label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

/** How far below its place an item starts, in dp. */
private const val RISE = 18
private const val STAGGER_MS = 30
private const val FADE_MS = 120
private const val GROW_MS = 250
