package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.customize.CustomizeScreen
import io.github.efrul.ozersheli.ui.customize.CustomizeUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Appearance (docs/design/screens.md §10): the live preview, the presets, shapes and dark mode. */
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
            ),
            onPreset = {},
            onShapes = {},
            onDarkMode = {},
            onBack = {},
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
                ),
                onPreset = {},
                onShapes = {},
                onDarkMode = {},
                onBack = {},
            )
        }
}
