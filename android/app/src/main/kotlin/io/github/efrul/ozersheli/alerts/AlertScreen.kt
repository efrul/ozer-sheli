@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.alerts

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.PolygonShape

/**
 * An alert over the whole screen (docs/design/screens.md §5): what it is, its name in large, and its buttons at the
 * bottom, in reach of the thumb: the first of them wide and filled. The shape around the icon turns slowly for as long
 * as it rings.
 */
@Composable
fun AlertScreen(alert: Alert, onButton: (AlertButton) -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val kind = stringResource(alert.kind.label)
    Surface(modifier.fillMaxSize(), color = colors.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TurningIcon(alert.kind.icon)
                // A timer without a name is called "טיימר" already.
                if (!alert.title.startsWith(kind)) {
                    Text(
                        text = kind,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.Center,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = if (alert.title.startsWith(kind)) 24.dp else 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Assertive },
                )
                Text(
                    text = alert.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Column(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .widthIn(max = 480.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                alert.buttons.firstOrNull()?.let { main ->
                    Button(
                        onClick = { onButton(main) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                    ) { Text(main.label, style = MaterialTheme.typography.titleLarge) }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    alert.buttons.drop(1).forEach { button ->
                        FilledTonalButton(
                            onClick = { onButton(button) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp),
                        ) { Text(button.label, textAlign = TextAlign.Center, maxLines = 2) }
                    }
                }
                TextButton(onClick = onOpen, modifier = Modifier.padding(top = 4.dp)) {
                    Text(stringResource(R.string.alert_open_app))
                }
            }
        }
    }
}

/** The icon of what came, in a shape that turns while it rings; still when the user keeps motion low. */
@Composable
private fun TurningIcon(icon: Int) {
    val colors = MaterialTheme.colorScheme
    val still = OzerTheme.reducedMotion
    val turn by if (still) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "alert").animateFloat(
            initialValue = 0f,
            targetValue = FULL_TURN,
            animationSpec = infiniteRepeatable(tween(TURN_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "turn",
        )
    }
    val shape = remember { PolygonShape(MaterialShapes.Cookie12Sided) }
    Box(contentAlignment = Alignment.Center) {
        Spacer(
            Modifier
                .size(132.dp)
                .graphicsLayer { rotationZ = turn }
                .clip(shape)
                .background(colors.primaryContainer),
        )
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = colors.onPrimaryContainer,
            modifier = Modifier.size(60.dp),
        )
    }
}

private const val FULL_TURN = 360f
private const val TURN_MS = 12_000
