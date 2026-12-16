@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.customize

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.common.ConnectedChoice
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SectionTitle

/** What the customization screen edits, resolved from the saved appearance. */
data class CustomizeUiState(
    val preset: PresetId = PresetId.DYNAMIC,
    val shapes: ShapeFamily = ShapeFamily.ROUNDED,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    /** Whether the app is dark right now (system or forced), for the preset previews. */
    val dark: Boolean = false,
    /** Wallpaper colors in previews; off in screenshot tests. */
    val dynamicColor: Boolean = true,
)

/**
 * Appearance (docs/design/screens.md §10): a live preview, the six style presets (each previewed in its own theme),
 * the shape family and dark mode. Changes are saved and applied at once.
 */
@Composable
fun CustomizeScreen(
    state: CustomizeUiState,
    onPreset: (PresetId) -> Unit,
    onShapes: (ShapeFamily) -> Unit,
    onDarkMode: (DarkMode) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.customize_title), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item("preview") {
                Surface(
                    shape = OzerTheme.shapes.cardLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
                ) {
                    MiniDashboard(Modifier.padding(16.dp), large = true)
                }
            }
            item("presets-title") { SectionTitle(stringResource(R.string.customize_style)) }
            item("presets") {
                // Opens with the chosen preset in view (one card before it, so it is not at the edge).
                val firstVisible = (StylePresets.all.indexOfFirst { it.id == state.preset } - 1).coerceAtLeast(0)
                val rowState = rememberLazyListState(initialFirstVisibleItemIndex = firstVisible)
                LazyRow(
                    state = rowState,
                    contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(StylePresets.all, key = { it.id.name }) { preset ->
                        PresetCard(
                            preset = preset,
                            selected = preset.id == state.preset,
                            dark = state.dark,
                            dynamicColor = state.dynamicColor,
                            onClick = { onPreset(preset.id) },
                        )
                    }
                }
            }
            item("shapes-title") { SectionTitle(stringResource(R.string.customize_shapes)) }
            item("shapes") {
                ConnectedChoice(
                    options = ShapeFamily.entries,
                    selected = state.shapes,
                    label = { stringResource(it.label) },
                    onSelect = onShapes,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                )
            }
            item("dark-title") { SectionTitle(stringResource(R.string.customize_dark)) }
            item("dark") {
                ConnectedChoice(
                    options = DarkMode.entries,
                    selected = state.darkMode,
                    label = { stringResource(darkModeLabel(it)) },
                    onSelect = onDarkMode,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                )
            }
            item("hint") {
                Text(
                    text = stringResource(R.string.customize_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 16.dp),
                )
            }
        }
    }
}

fun darkModeLabel(mode: DarkMode): Int = when (mode) {
    DarkMode.SYSTEM -> R.string.dark_system
    DarkMode.LIGHT -> R.string.dark_light
    DarkMode.DARK -> R.string.dark_dark
}

@Composable
private fun PresetCard(
    preset: StylePreset,
    selected: Boolean,
    dark: Boolean,
    dynamicColor: Boolean,
    onClick: () -> Unit,
) {
    val name = stringResource(preset.id.label)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .width(136.dp)
            .semantics {
                this.selected = selected
                role = Role.RadioButton
            },
    ) {
        OzerTheme(
            preset = preset,
            darkTheme = dark,
            dynamicColor = dynamicColor && preset.source == ColorSource.WALLPAPER,
        ) {
            Surface(
                onClick = onClick,
                shape = OzerTheme.shapes.card,
                color = MaterialTheme.colorScheme.surface,
                border = if (selected) {
                    BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                },
                modifier = Modifier.size(width = 136.dp, height = 176.dp),
            ) {
                MiniDashboard(Modifier.padding(12.dp), large = false)
            }
        }
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A tiny dashboard in the current theme: greeting, a list card with progress, a note, and the command pill. */
@Composable
private fun MiniDashboard(modifier: Modifier = Modifier, large: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shapes = OzerTheme.shapes
    val scale = if (large) 1f else 0.62f
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy((8 * scale).dp)) {
        Text(
            text = stringResource(R.string.greeting_evening),
            style = if (large) {
                MaterialTheme.typography.headlineSmallEmphasized
            } else {
                MaterialTheme.typography.titleSmallEmphasized
            },
            color = colors.onSurface,
            maxLines = 1,
        )
        Row(horizontalArrangement = Arrangement.spacedBy((8 * scale).dp)) {
            IconContainer(
                icon = OzerIcons.Timer,
                index = 0,
                size = (40 * scale).dp,
                iconSize = (20 * scale).dp,
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            )
            IconContainer(
                icon = OzerIcons.Note,
                index = 1,
                size = (40 * scale).dp,
                iconSize = (20 * scale).dp,
                containerColor = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
            )
            IconContainer(
                icon = OzerIcons.Alarm,
                index = 2,
                size = (40 * scale).dp,
                iconSize = (20 * scale).dp,
                containerColor = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
            )
        }
        Surface(shape = shapes.card, color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding((10 * scale).dp), verticalArrangement = Arrangement.spacedBy((6 * scale).dp)) {
                Text(
                    text = stringResource(R.string.customize_sample_list),
                    style = if (large) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
                LinearWavyProgressIndicator(progress = { 0.4f }, modifier = Modifier.fillMaxWidth())
            }
        }
        if (large) {
            val tint = OzerTheme.noteTints.first()
            Surface(
                shape = shapes.note,
                color = tint.container,
                contentColor = tint.content,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.customize_sample_note),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        Spacer(Modifier.height((4 * scale).dp))
        Surface(shape = shapes.bar, color = colors.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(
                    start = (14 * scale).dp,
                    end = (6 * scale).dp,
                    top = (6 * scale).dp,
                    bottom = (
                        6 *
                            scale
                        ).dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.customize_sample_bar),
                    style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size((36 * scale).dp),
                ) {
                    Surface(shape = shapes.fab, color = colors.primary, modifier = Modifier.fillMaxSize()) {}
                    Icon(
                        painter = painterResource(OzerIcons.MicFilled),
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size((18 * scale).dp),
                    )
                }
            }
        }
    }
}
