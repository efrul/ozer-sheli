@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/** The one bar of tools that floats over the end of what is written: a note, a list (docs/design/screens.md §4, §6). */
@Composable
internal fun FloatingTools(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = colors.surfaceBright,
        contentColor = colors.onSurface,
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            content = content,
        )
    }
}

/**
 * A tool of [FloatingTools]; [on] fills it, and null is a tool that only does something. It has only an icon, so a long
 * press says what it is.
 */
@Composable
internal fun Tool(@DrawableRes icon: Int, label: String, on: Boolean?, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val tint = if (on == true) colors.onPrimaryContainer else colors.onSurface
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(width = 50.dp, height = 46.dp)
                .clip(CircleShape)
                .background(if (on == true) colors.primaryContainer else Color.Transparent)
                .clickable(enabled = enabled, onClick = onClick, role = Role.Button)
                .semantics {
                    contentDescription = label
                    if (on != null) toggleableState = ToggleableState(on)
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            )
        }
    }
}

/** The microphone among the tools; while it listens, it stops. */
@Composable
internal fun DictateTool(listening: Boolean, onClick: () -> Unit) {
    Tool(
        icon = if (listening) OzerIcons.Stop else OzerIcons.Mic,
        label = stringResource(if (listening) R.string.note_dictate_stop else R.string.note_dictate),
        on = listening,
        onClick = onClick,
    )
}

/** The room that content leaves at its end for [FloatingTools], so that its last line can be scrolled above them. */
internal val TOOLS_ROOM: Dp = 92.dp
