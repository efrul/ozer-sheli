package io.github.efrul.ozersheli.ui.icons

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ShortcutPicture
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.Panel

/** One of [IconGrid]: an icon of the home screen with its name under it. */
@Immutable
internal class NamedIcon(val icon: ShortcutIcon, val label: String, val onClick: () -> Unit)

/** [icons] with their names, side by side as on the phone's home screen. */
@Composable
internal fun IconGrid(icons: List<NamedIcon>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.padding(horizontal = 8.dp)) {
        val across = (maxWidth / CELL).toInt().coerceIn(3, 8)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            icons.chunked(across).forEach { line ->
                Row {
                    line.forEach { named ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(OzerTheme.shapes.tile)
                                .clickable(role = Role.Button, onClick = named.onClick)
                                .padding(horizontal = 2.dp, vertical = 10.dp),
                        ) {
                            ShortcutPicture(named.icon)
                            Text(
                                text = named.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(across - line.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private val CELL = 84.dp

/** Every icon, to choose one for an action or an automation; [chosen] is the one it has, or that fits its name. */
@Composable
internal fun IconPanel(chosen: ShortcutIcon, onPick: (ShortcutIcon) -> Unit, onDismiss: () -> Unit) {
    Panel(onDismiss = onDismiss, title = stringResource(R.string.icon_pick_title), full = true) {
        // The one it has is in sight from the start, with some of those before it.
        val state =
            rememberLazyGridState(initialFirstVisibleItemIndex = remember { (chosen.ordinal - 8).coerceAtLeast(0) })
        LazyVerticalGrid(
            columns = GridCells.Adaptive(64.dp),
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .padding(horizontal = OzerTheme.spacing.screen),
        ) {
            items(ShortcutIcon.entries, key = { it.id }) { icon ->
                val label = stringResource(icon.label)
                val picked = icon == chosen
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .background(
                            color = if (picked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            shape = OzerTheme.shapes.tile,
                        )
                        .clip(OzerTheme.shapes.tile)
                        .clickable(role = Role.Button) { onPick(icon) }
                        .semantics {
                            contentDescription = label
                            selected = picked
                        }
                        .aspectRatio(1f),
                ) { ShortcutPicture(icon, size = 48.dp) }
            }
        }
    }
}
