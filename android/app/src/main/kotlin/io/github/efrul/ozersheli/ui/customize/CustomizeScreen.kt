@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.customize

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.AddressForm
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.WavyProgress
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.ContrastLevel
import io.github.efrul.ozersheli.designsystem.theme.FontChoice
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.OzerFonts
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.SeedColors
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.SpacingDensity
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.common.ConnectedChoice
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SectionTitle
import io.github.efrul.ozersheli.ui.settings.SwitchRow

/** What the customization screen edits, resolved from the saved appearance. */
data class CustomizeUiState(
    val preset: PresetId = PresetId.DYNAMIC,
    val shapes: ShapeFamily = ShapeFamily.ROUNDED,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    /** Whether the app is dark right now (system or forced), for the preset previews. */
    val dark: Boolean = false,
    /** Wallpaper colors in previews; off in screenshot tests. */
    val dynamicColor: Boolean = true,
    /** Where the colors come from now. */
    val colorSource: ColorSource = ColorSource.WALLPAPER,
    /** The seed in use when [colorSource] is [ColorSource.SEED]: the chosen one, or the preset's until one is chosen. */
    val seed: Int = StylePresets.SEED_BLUE,
    /** The preset's own seed. When it is not one of the 12 ready-made colors it gets a swatch of its own. */
    val presetSeed: Int = StylePresets.SEED_BLUE,
    /** The device has wallpaper colors (Android 12+); otherwise the colors always come from a seed. */
    val wallpaperColors: Boolean = true,
    /** The contrast level the user picked; null follows the preset and the system, and the screen shows the level in use. */
    val contrast: ContrastLevel? = null,
    val font: FontChoice = FontChoice.HEEBO,
    val density: SpacingDensity = SpacingDensity.DEFAULT,
    val reducedMotion: Boolean = false,
    /** How the app addresses the user. */
    val addressForm: AddressForm = AddressForm.PLURAL,
)

/** What the appearance screen can change. Each choice is saved, and shows, at once. */
data class CustomizeActions(
    val onPreset: (PresetId) -> Unit = {},
    val onColorSource: (ColorSource) -> Unit = {},
    val onSeed: (Int) -> Unit = {},
    val onContrast: (ContrastLevel) -> Unit = {},
    val onFont: (FontChoice) -> Unit = {},
    val onShapes: (ShapeFamily) -> Unit = {},
    val onDensity: (SpacingDensity) -> Unit = {},
    val onReducedMotion: (Boolean) -> Unit = {},
    val onAddressForm: (AddressForm) -> Unit = {},
    val onDarkMode: (DarkMode) -> Unit = {},
    val onBack: () -> Unit = {},
)

/**
 * Appearance (docs/design/screens.md §10): a live preview, the six style presets (each previewed in its own theme),
 * then the parameters changed on top of the preset: color, light or dark, contrast, font, shapes, density and motion;
 * and how the app addresses the user. Changes are saved and applied at once.
 */
@Composable
fun CustomizeScreen(state: CustomizeUiState, actions: CustomizeActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.customize_title), onBack = actions.onBack) },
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
                            onClick = { actions.onPreset(preset.id) },
                        )
                    }
                }
            }
            item("color-title") { SectionTitle(stringResource(R.string.customize_color)) }
            item("color") { ColorChoice(state, actions) }
            item("dark-title") { SectionTitle(stringResource(R.string.customize_dark)) }
            item("dark") {
                ConnectedChoice(
                    options = DarkMode.entries,
                    selected = state.darkMode,
                    label = { stringResource(darkModeLabel(it)) },
                    onSelect = actions.onDarkMode,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                )
            }
            item("contrast-title") { SectionTitle(stringResource(R.string.customize_contrast)) }
            item("contrast") {
                ConnectedChoice(
                    options = ContrastLevel.entries,
                    selected = state.contrast ?: ContrastLevel.nearest(OzerTheme.contrast),
                    label = { stringResource(it.label) },
                    onSelect = actions.onContrast,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                )
            }
            item("font-title") { SectionTitle(stringResource(R.string.customize_font)) }
            item("font") { FontChoices(selected = state.font, onSelect = actions.onFont) }
            item("shapes-title") { SectionTitle(stringResource(R.string.customize_shapes)) }
            item("shapes") {
                ConnectedChoice(
                    options = ShapeFamily.entries,
                    selected = state.shapes,
                    label = { stringResource(it.label) },
                    onSelect = actions.onShapes,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                )
            }
            item("density-title") { SectionTitle(stringResource(R.string.customize_density_motion)) }
            item("density") {
                ConnectedChoice(
                    options = SpacingDensity.entries,
                    selected = state.density,
                    label = { stringResource(it.label) },
                    onSelect = actions.onDensity,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                )
            }
            item("motion") {
                RowGroup(Modifier.padding(top = 10.dp)) {
                    SwitchRow(
                        title = stringResource(R.string.customize_reduced_motion),
                        body = stringResource(R.string.customize_reduced_motion_body),
                        checked = state.reducedMotion,
                        onChange = actions.onReducedMotion,
                    )
                }
            }
            item("address-title") { SectionTitle(stringResource(R.string.customize_address)) }
            item("address") {
                ConnectedChoice(
                    options = AddressForm.entries,
                    selected = state.addressForm,
                    label = { stringResource(addressLabel(it)) },
                    onSelect = actions.onAddressForm,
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

/**
 * "צבע": the wallpaper or a chosen color, then the swatches: the preset's own color when it is not one of the 12, the
 * 12 ready-made colors, and "גוון אחר", which opens a hue picker. A swatch also switches the colors to it.
 */
@Composable
private fun ColorChoice(state: CustomizeUiState, actions: CustomizeActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val chosen = state.seed.takeIf { state.colorSource == ColorSource.SEED }
    val presetOwn = state.presetSeed.takeIf { seed -> SeedColors.all.none { it.argb == seed } }
    val custom = chosen?.takeIf { seed -> seed != presetOwn && SeedColors.all.none { it.argb == seed } }
    Column(
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.wallpaperColors) {
            ConnectedChoice(
                options = listOf(ColorSource.WALLPAPER, ColorSource.SEED),
                selected = state.colorSource,
                label = {
                    stringResource(
                        if (it ==
                            ColorSource.WALLPAPER
                        ) {
                            R.string.customize_color_wallpaper
                        } else {
                            R.string.customize_color_seed
                        },
                    )
                },
                onSelect = actions.onColorSource,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(SWATCH_GAP),
            verticalArrangement = Arrangement.spacedBy(SWATCH_GAP),
            modifier = Modifier.semantics { isTraversalGroup = true },
        ) {
            if (presetOwn != null) {
                Swatch(
                    color = Color(presetOwn),
                    label = stringResource(R.string.customize_color_preset),
                    selected = chosen == presetOwn,
                    onClick = { actions.onSeed(presetOwn) },
                )
            }
            SeedColors.all.forEach { color ->
                Swatch(
                    color = Color(color.argb),
                    label = stringResource(color.label),
                    selected = chosen == color.argb,
                    onClick = { actions.onSeed(color.argb) },
                )
            }
            CustomSwatch(custom = custom, onClick = { picking = true })
        }
    }
    if (picking) {
        HueDialog(
            initial = chosen ?: state.seed,
            onPick = {
                picking = false
                actions.onSeed(it)
            },
            onDismiss = { picking = false },
        )
    }
}

/** The four fonts, two by two: a sample in each font, and its name. */
@Composable
private fun FontChoices(selected: FontChoice, onSelect: (FontChoice) -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FontChoice.entries.chunked(2).forEach { row ->
            // Each font has its own line height: the row takes the taller card's, so the two match.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                row.forEach { font ->
                    FontCard(
                        font = font,
                        selected = font == selected,
                        onClick = { onSelect(font) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun FontCard(font: FontChoice, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    // Marked like a preset card: a thick border in the primary color, and the name in it.
    Surface(
        shape = OzerTheme.shapes.card,
        color = colors.surfaceContainerLow,
        border = if (selected) BorderStroke(3.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.customize_font_sample),
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = OzerFonts.family(font)),
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
            Text(
                text = stringResource(
                    R.string.customize_font_name,
                    stringResource(font.label),
                    stringResource(font.note),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
}

@StringRes
private fun addressLabel(form: AddressForm): Int = when (form) {
    AddressForm.PLURAL -> R.string.customize_address_plural
    AddressForm.MASCULINE -> R.string.customize_address_masculine
    AddressForm.FEMININE -> R.string.customize_address_feminine
}

/** A ready-made color. The chosen one gets a ring and a check mark. */
@Composable
private fun Swatch(color: Color, label: String, selected: Boolean, onClick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(SWATCH_TARGET)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(
            modifier = Modifier
                .size(SWATCH_SIZE)
                .then(if (selected) Modifier.border(2.dp, ring, CircleShape).padding(4.dp) else Modifier)
                .background(color, CircleShape),
        )
        if (selected) {
            Icon(
                painter = painterResource(OzerIcons.Check),
                contentDescription = null,
                tint = onSwatch(color),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** "גוון אחר": a hue wheel; once a hue was picked, that color in the middle, chosen. */
@Composable
private fun CustomSwatch(custom: Int?, onClick: () -> Unit) {
    val label = stringResource(R.string.customize_color_custom)
    val middle = custom?.let { Color(it) } ?: MaterialTheme.colorScheme.surface
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(SWATCH_TARGET)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = custom != null
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(SWATCH_SIZE)
                .background(Brush.sweepGradient(HUE_WHEEL), CircleShape),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(middle, CircleShape),
            )
            Icon(
                painter = painterResource(if (custom != null) OzerIcons.Check else OzerIcons.Palette),
                contentDescription = null,
                tint = if (custom != null) onSwatch(middle) else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** Picks a hue for a custom seed: a large sample and a hue slider. TalkBack names the closest ready-made color. */
@Composable
private fun HueDialog(initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var hue by rememberSaveable { mutableFloatStateOf(OzerColors.hue(initial).toFloat()) }
    val seed = OzerColors.seedFromHue(hue.toDouble())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.customize_hue_title)) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(Color(seed), CircleShape),
                )
                HueSlider(hue = hue, onHue = { hue = it }, seed = seed)
            }
        },
        confirmButton = { TextButton(onClick = { onPick(seed) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun HueSlider(hue: Float, onHue: (Float) -> Unit, seed: Int) {
    // The track is drawn left to right; in RTL the slider's start is on the right, so the hues run the other way.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val stops = remember(rtl) {
        val hues = List(HUE_STOPS + 1) { Color(OzerColors.seedFromHue(it * 360.0 / HUE_STOPS)) }
        if (rtl) hues.reversed() else hues
    }
    val label = stringResource(R.string.customize_hue)
    val name = stringResource(SeedColors.nearest(seed).label)
    val state = remember { SliderState(hue, 0, 0f..359f) }
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onHue(it)
        },
        colors = SliderDefaults.colors(thumbColor = Color(seed)),
        track = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(Brush.horizontalGradient(stops), CircleShape),
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = label
                stateDescription = name
            },
    )
}

/** Black or white, whichever reads on [color]. */
private fun onSwatch(color: Color): Color = if (OzerColors.luminance(color.toArgb()) > 0.4) Color.Black else Color.White

private val SWATCH_TARGET = 48.dp
private val SWATCH_SIZE = 40.dp
private val SWATCH_GAP = 4.dp
private const val HUE_STOPS = 12
private val HUE_WHEEL = List(7) { Color.hsv((it * 60f) % 360f, 0.7f, 0.9f) }

fun darkModeLabel(mode: DarkMode): Int = when (mode) {
    DarkMode.SYSTEM -> R.string.dark_system
    DarkMode.LIGHT -> R.string.dark_light
    DarkMode.DARK -> R.string.dark_dark
}

@Composable
internal fun PresetCard(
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
                // A picture of the dashboard, in a card of one size: its text does not grow with the system's.
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density)) {
                    MiniDashboard(Modifier.padding(12.dp), large = false)
                }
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
                icon = OzerIcons.Reminder,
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
                WavyProgress(progress = { 0.4f }, modifier = Modifier.fillMaxWidth())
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
