package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle

/** One of a few short [options], side by side on a [track] as wide as the modifier says; the chosen one is filled. */
@Composable
internal fun <T> SideChoice(
    options: List<T>,
    chosen: T,
    onChoose: (T) -> Unit,
    modifier: Modifier = Modifier,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    label: @Composable (T) -> String,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .height(SIDE_CHOICE_HEIGHT)
            .background(track, CircleShape)
            .padding(4.dp),
    ) {
        options.forEach { option ->
            val on = option == chosen
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(if (on) colors.primary else colors.primary.copy(alpha = 0f))
                    .clickable(role = Role.Tab) { onChoose(option) }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = rowTitleStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = if (on) colors.onPrimary else colors.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

internal val SIDE_CHOICE_HEIGHT = 46.dp
