package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.ContrastLevel
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.customize.CustomizeActions
import io.github.efrul.ozersheli.ui.customize.CustomizeScreen
import io.github.efrul.ozersheli.ui.customize.CustomizeUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Appearance (docs/design/screens.md §10): the live preview, the presets, color, light or dark, contrast and shapes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class CustomizeScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun expressive() = compose.capture("customize") {
        CustomizeScreen(
            state = CustomizeUiState(
                preset = PresetId.EXPRESSIVE,
                shapes = StylePresets.Expressive.shapes,
                darkMode = DarkMode.SYSTEM,
                dark = false,
                dynamicColor = false,
                presetSeed = StylePresets.Expressive.seed,
            ),
            actions = CustomizeActions(),
        )
    }

    @Test
    fun calmSharpDark() =
        compose.capture("customize_calm_sharp_dark", StylePresets.Calm, dark = true, ShapeFamily.SHARP) {
            CustomizeScreen(
                state = CustomizeUiState(
                    preset = PresetId.CALM,
                    shapes = ShapeFamily.SHARP,
                    darkMode = DarkMode.DARK,
                    dark = true,
                    dynamicColor = false,
                    colorSource = ColorSource.SEED,
                    seed = StylePresets.Calm.seed,
                    presetSeed = StylePresets.Calm.seed,
                ),
                actions = CustomizeActions(),
            )
        }

    /** The dynamic preset with red chosen instead of the wallpaper, and medium contrast: the color section in view. */
    @Test
    fun redMediumContrast() {
        val red = 0xFFD9443A.toInt()
        val look = StylePresets.customized("DYNAMIC", colorSource = "SEED", seed = red, contrast = "MEDIUM")
        compose.setThemed(look) {
            CustomizeScreen(
                state = CustomizeUiState(
                    preset = PresetId.DYNAMIC,
                    shapes = look.shapes,
                    dynamicColor = false,
                    colorSource = ColorSource.SEED,
                    seed = red,
                    presetSeed = StylePresets.Dynamic.seed,
                    contrast = ContrastLevel.MEDIUM,
                ),
                actions = CustomizeActions(),
            )
        }
        compose.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        ).performScrollToKey("presets-title")
        compose.onRoot().captureRoboImage(Shots.path("customize_color"))
    }
}
