package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/** What the parts of a [StepPill] are called for a screen reader. */
data class StepLabels(val pick: String, val previous: String, val next: String)

/**
 * A title that can be stepped: what is shown now (a month, a day) between arrows to what is before and after it. A tap
 * on the title opens a choice of another one. The text shrinks to fit rather than being cut. [tight] is for a pill with
 * little room: its arrows are narrower, and its text may shrink further.
 */
@Composable
internal fun StepPill(
    title: String,
    subtitle: String?,
    labels: StepLabels,
    onPick: () -> Unit,
    onStep: (forward: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    tight: Boolean = false,
) {
    val arrow = Modifier.width(if (tight) TIGHT_ARROW else ARROW)
    Row(
        modifier = modifier
            .height(STEP_PILL_HEIGHT)
            .background(color, CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // In a right-to-left layout the first arrow is on the right: what comes before, as on a calendar.
        IconButton(onClick = { onStep(false) }, modifier = arrow) {
            Icon(painterResource(OzerIcons.ChevronStart), labels.previous)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .height(STEP_PILL_HEIGHT)
                // Text as wide as the tight pill would lose its corners in a circle.
                .clip(if (tight) RoundedCornerShape(12.dp) else CircleShape)
                .clickable(onClickLabel = labels.pick, role = Role.Button, onClick = onPick)
                .semantics(mergeDescendants = true) { heading() },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(if (tight) 4.dp else 10.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 20.sp.within(26.dp),
                    ),
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 10.sp.within(if (tight) 12.dp else 14.dp),
                        maxFontSize = 16.sp.within(21.dp),
                        stepSize = 0.5.sp,
                    ),
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(painterResource(OzerIcons.ExpandMore), contentDescription = null, modifier = Modifier.size(18.dp))
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = rowDetailStyle.copy(lineHeight = 14.sp.within(19.dp)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 8.sp.within(if (tight) 9.dp else 11.dp),
                        maxFontSize = 12.sp.within(16.dp),
                        stepSize = 0.5.sp,
                    ),
                    modifier = Modifier.padding(horizontal = if (tight) 2.dp else 0.dp),
                )
            }
        }
        IconButton(onClick = { onStep(true) }, modifier = arrow) {
            Icon(painterResource(OzerIcons.Forward), labels.next)
        }
    }
}

/** This size, or as large as fits in [room]: the pill is as high for every font size, and both of its lines are in it. */
@Composable
private fun TextUnit.within(room: Dp): TextUnit = with(LocalDensity.current) {
    if (toDp() >
        room
    ) {
        room.toSp()
    } else {
        this@within
    }
}

/**
 * The top bar of a screen whose title is what it is on now (a month, a day): [StepPill] between back and [actions].
 * [tight] when there are two of them, so that the title still has room on a small phone.
 */
@Composable
internal fun StepBar(
    title: String,
    subtitle: String?,
    labels: StepLabels,
    onPick: () -> Unit,
    onStep: (forward: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    tight: Boolean = false,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier
            .statusBarsPadding()
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionIcon(OzerIcons.Back, stringResource(R.string.nav_back), onBack)
        StepPill(title, subtitle, labels, onPick, onStep, Modifier.weight(1f), tight = tight)
        actions()
    }
}

internal val STEP_PILL_HEIGHT = 48.dp
private val ARROW = 38.dp
private val TIGHT_ARROW = 30.dp
