package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import kotlin.math.PI
import kotlin.math.sin

/**
 * Listening indicator: rounded bars that follow the speech level, with a slow wave between them
 * (docs/design/README.md §9). With reduced motion the bars only follow the level.
 *
 * @param level speech level 0..1 (normalized RMS), read on every frame.
 */
@Composable
fun ListeningIndicator(
    level: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    bars: Int = 5,
) {
    val reduced = OzerTheme.reducedMotion
    val phase by if (reduced) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "listening").animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(durationMillis = 1200, easing = LinearEasing), RepeatMode.Restart),
            label = "phase",
        )
    }
    val description = stringResource(R.string.ds_listening_indicator)
    Canvas(modifier.size(44.dp, 24.dp).semantics { contentDescription = description }) {
        val gap = size.width / (bars * 2f)
        val barWidth = gap
        val amplitude = level().coerceIn(0f, 1f)
        for (i in 0 until bars) {
            val wave = (sin(phase + i * 0.9f) + 1f) / 2f
            val fraction = (0.25f + 0.75f * (0.35f * wave + 0.65f * amplitude * (0.6f + 0.4f * wave))).coerceIn(
                0.2f,
                1f,
            )
            val h = size.height * fraction
            val x = gap / 2f + i * (barWidth + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, (size.height - h) / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

/**
 * "Thinking" indicator: M3E [ContainedLoadingIndicator] (still experimental, so it is wrapped here only).
 * Most requests finish in well under 100ms, so callers show it only after a short delay.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThinkingIndicator(modifier: Modifier = Modifier, contained: Boolean = true) {
    val description = stringResource(R.string.ds_thinking)
    val semantics = modifier.semantics { contentDescription = description }
    when {
        OzerTheme.reducedMotion -> ContainedLoadingIndicator(progress = { 0.7f }, modifier = semantics)
        contained -> ContainedLoadingIndicator(modifier = semantics)
        else -> LoadingIndicator(modifier = semantics)
    }
}

/**
 * Determinate progress as the M3E wavy line. The wave keeps its shape but travels only for [moving] work, and never
 * when motion is reduced (the high-contrast style, or the system's "remove animations"). Once it travels, the
 * indicator redraws every frame for as long as it is on screen, even while the line is flat at 0%, so the screen never
 * settles: that spends battery on a value that does not change, and UI automation that waits for an idle screen never
 * gets its turn. A stored value, such as a list's done items or a style preview, therefore keeps a still wave.
 *
 * @param moving true only while the work it shows is running, such as a download.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavyProgress(progress: () -> Float, modifier: Modifier = Modifier, moving: Boolean = false) {
    LinearWavyProgressIndicator(
        progress = progress,
        modifier = modifier,
        waveSpeed = waveSpeed(moving = moving, reducedMotion = OzerTheme.reducedMotion),
    )
}

/**
 * The speed of the wave in [WavyProgress]: the library's default (one wavelength a second), or zero, with which the
 * indicator starts no animation at all.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun waveSpeed(moving: Boolean, reducedMotion: Boolean): Dp =
    if (moving && !reducedMotion) WavyProgressIndicatorDefaults.LinearDeterminateWavelength else 0.dp

/**
 * Soft glow along the bottom screen edge while listening, in primary and tertiary (Gemini-style).
 * The glow breathes slowly unless motion is reduced.
 */
@Composable
fun ListeningGlow(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val reduced = OzerTheme.reducedMotion
    val breathe by if (reduced) {
        remember { mutableFloatStateOf(1f) }
    } else {
        rememberInfiniteTransition(label = "glow").animateFloat(
            initialValue = 0.75f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 2800), RepeatMode.Reverse),
            label = "breathe",
        )
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        glow(primary.copy(alpha = 0.55f * breathe), Offset(w / 2f, h * 1.08f), w * 0.75f * breathe)
        glow(tertiary.copy(alpha = 0.45f * breathe), Offset(w * 0.06f, h * 1.04f), w * 0.45f)
        glow(tertiary.copy(alpha = 0.45f * breathe), Offset(w * 0.94f, h * 1.04f), w * 0.45f)
    }
}

/**
 * Light of [color] around [center]. It is drawn again on every frame while the glow breathes, so it fills only the part
 * of the window that the light reaches, at its bottom, and not all of it.
 */
private fun DrawScope.glow(color: Color, center: Offset, radius: Float) {
    val left = (center.x - radius).coerceAtLeast(0f)
    val top = (center.y - radius).coerceIn(0f, size.height)
    val right = (center.x + radius).coerceAtMost(size.width)
    drawRect(
        brush = Brush.radialGradient(listOf(color, Color.Transparent), center, radius),
        topLeft = Offset(left, top),
        size = Size(right - left, size.height - top),
    )
}
