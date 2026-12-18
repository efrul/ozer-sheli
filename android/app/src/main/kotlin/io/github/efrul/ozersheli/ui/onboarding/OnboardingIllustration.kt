package io.github.efrul.ozersheli.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.theme.DoneShape

/**
 * The picture at the top of each onboarding step (docs/design/screens.md §11, design review D11): a phone with the
 * assistant's pill on an M3E cookie, as in the sketch, with the step's icon in the pill. Steps that send the user to
 * the system's settings get an arrow out of the phone. Decorative: screen readers skip it.
 */
@Composable
fun OnboardingIllustration(step: OnboardingStep, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val arrow = step == OnboardingStep.ASSISTANT || step == OnboardingStep.ACCESS || step == OnboardingStep.MORE
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(ILLUSTRATION_HEIGHT)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(176.dp)
                .background(colors.primaryContainer, DoneShape),
        )
        Phone(step)
        if (arrow) {
            Arrow(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 40.dp, bottom = 36.dp)
                    .size(width = 56.dp, height = 64.dp),
            )
        }
    }
}

@Composable
private fun Phone(step: OnboardingStep) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .rotate(8f)
            .size(width = 112.dp, height = 176.dp)
            .background(colors.surface, shape)
            .border(3.dp, colors.onSurface, shape)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        for (width in LINE_WIDTHS) {
            Box(
                Modifier
                    .fillMaxWidth(width)
                    .height(7.dp)
                    .background(colors.primaryContainer, CircleShape),
            )
        }
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(colors.secondaryContainer, CircleShape)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .background(colors.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(step.icon),
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(12.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .fillMaxWidth(0.7f)
                    .height(6.dp)
                    .background(colors.onSecondaryContainer.copy(alpha = 0.25f), CircleShape),
            )
        }
    }
}

/** A curved arrow out of the phone, up and away from it, toward the settings the step opens (as in the sketch). */
@Composable
private fun Arrow(modifier: Modifier) {
    val color = MaterialTheme.colorScheme.tertiary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        val stroke = 4.dp.toPx()
        fun x(fraction: Float) = if (rtl) size.width * fraction else size.width * (1 - fraction)
        val tip = Offset(x(0.9f), size.height * 0.1f)
        val curve = Path().apply {
            moveTo(x(0.1f), size.height * 0.95f)
            quadraticTo(x(0.15f), size.height * 0.25f, tip.x, tip.y)
        }
        drawPath(curve, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
        val head = Path().apply {
            moveTo(x(0.55f), size.height * 0.1f)
            lineTo(tip.x, tip.y)
            lineTo(x(0.82f), size.height * 0.45f)
        }
        drawPath(head, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private val ILLUSTRATION_HEIGHT = 208.dp
private val LINE_WIDTHS = listOf(0.9f, 0.7f, 0.85f, 0.5f)
