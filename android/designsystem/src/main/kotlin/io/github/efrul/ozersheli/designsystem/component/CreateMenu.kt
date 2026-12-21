package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
 * first, and leave together. [title] names the menu for TalkBack.
 */
@Composable
fun CreateMenu(
    visible: Boolean,
    items: List<ChipItem>,
    title: String,
    onClick: (ChipItem) -> Unit,
    modifier: Modifier = Modifier,
) = CreateMenu(updateTransition(visible, label = "create menu"), items, title, onClick, modifier)

/**
 * The menu on a [transition] that other parts of the screen move with: its dim ([CreateMenuScrim]), and what stands
 * behind the bar ([createMenuEffects]).
 */
@Composable
fun CreateMenu(
    transition: Transition<Boolean>,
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
    val fade = fadeOut(createMenuEffects())
    val exit = if (reduced) fade else fade + scaleOut(createMenuEffects(), targetScale = 0.8f, transformOrigin = origin)
    // The items animate on their own (animateEnterExit); the menu itself just waits for them.
    transition.AnimatedVisibility(
        visible = { it },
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
                CreateMenuItem(
                    item = item,
                    onClick = { onClick(item) },
                    modifier = Modifier.animateEnterExit(enter = enter, exit = exit),
                )
            }
        }
    }
}

/** The dim behind an open [CreateMenu], on the menu's [transition]. A tap on it closes the menu ([onClose]). */
@Composable
fun CreateMenuScrim(transition: Transition<Boolean>, onClose: () -> Unit, modifier: Modifier = Modifier) {
    transition.AnimatedVisibility(
        visible = { it },
        modifier = modifier,
        enter = fadeIn(createMenuEffects()),
        exit = fadeOut(createMenuEffects()),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                .clickable(interactionSource = null, indication = null, onClick = onClose),
        )
    }
}

/**
 * The time that colors and transparency take when the menu opens or closes. The dim, the items, the "+" and the fade
 * behind the bar all use it, so they end together and nothing on the screen changes at once.
 */
@Composable
fun <T> createMenuEffects(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultEffectsSpec()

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
