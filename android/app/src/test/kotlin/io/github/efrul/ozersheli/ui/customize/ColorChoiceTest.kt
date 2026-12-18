package io.github.efrul.ozersheli.ui.customize

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.ContrastLevel
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The appearance screen's color and contrast (the design review, D12): what each choice sends. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ColorChoiceTest {
    @get:Rule
    val compose = createComposeRule()

    private val red = 0xFFD9443A.toInt()

    private fun show(state: CustomizeUiState, actions: CustomizeActions) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            CustomizeScreen(state = state.copy(dynamicColor = false), actions = actions)
        }
    }

    @Test
    fun aSwatchChoosesItsColor() {
        var seed: Int? = null
        show(CustomizeUiState(colorSource = ColorSource.WALLPAPER), CustomizeActions(onSeed = { seed = it }))
        compose.onNodeWithContentDescription("אדום").performScrollTo().assertIsNotSelected().performClick()
        assertEquals(red, seed)
    }

    @Test
    fun theChosenColorIsSelectedOnlyWithASeedSource() {
        show(CustomizeUiState(colorSource = ColorSource.SEED, seed = red), CustomizeActions())
        compose.onNodeWithContentDescription("אדום").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("כחול").assertIsNotSelected()
        compose.onNodeWithText("צבע לבחירה").assertIsOn()
    }

    @Test
    fun theWallpaperIsOneTapAway() {
        var source: ColorSource? = null
        show(
            CustomizeUiState(colorSource = ColorSource.SEED, seed = red),
            CustomizeActions(onColorSource = {
                source =
                    it
            }),
        )
        compose.onNodeWithText("מהטפט").performScrollTo().performClick()
        assertEquals(ColorSource.WALLPAPER, source)
    }

    @Test
    fun withoutWallpaperColorsThereIsNoSourceChoice() {
        show(CustomizeUiState(colorSource = ColorSource.SEED, wallpaperColors = false), CustomizeActions())
        compose.onNodeWithText("מהטפט").assertDoesNotExist()
        compose.onNodeWithContentDescription("כחול").performScrollTo().assertIsSelected()
    }

    @Test
    fun aPresetColorOutsideTheTwelveGetsASwatch() {
        val calm = StylePresets.Calm.seed
        show(
            CustomizeUiState(preset = PresetId.CALM, colorSource = ColorSource.SEED, seed = calm, presetSeed = calm),
            CustomizeActions(),
        )
        compose.onNodeWithContentDescription("צבע הסגנון").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("גוון אחר").assertIsNotSelected()
    }

    @Test
    fun aPresetColorAmongTheTwelveHasNoSwatchOfItsOwn() {
        show(CustomizeUiState(presetSeed = StylePresets.SEED_BLUE), CustomizeActions())
        compose.onNodeWithContentDescription("כחול").performScrollTo()
        compose.onNodeWithContentDescription("צבע הסגנון").assertDoesNotExist()
    }

    @Test
    fun anotherHueIsPickedInADialog() {
        var seed: Int? = null
        val custom = OzerColors.seedFromHue(200.0)
        show(CustomizeUiState(colorSource = ColorSource.SEED, seed = custom), CustomizeActions(onSeed = { seed = it }))
        compose.onNodeWithContentDescription("גוון אחר").performScrollTo().assertIsSelected().performClick()
        compose.onNodeWithText("בחירת גוון").assertExists()
        compose.onNodeWithText("אישור").performClick()
        assertEquals("the hue that was there, unchanged", custom, seed)
        compose.onNodeWithText("בחירת גוון").assertDoesNotExist()
    }

    @Test
    fun contrastShowsTheLevelInUseAndSendsAChoice() {
        var level: ContrastLevel? = null
        show(CustomizeUiState(), CustomizeActions(onContrast = { level = it }))
        compose.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        ).performScrollToKey("contrast")
        // "רגילה" is also a density, further down: the first one is the contrast's.
        compose.onAllNodesWithText("רגילה").onFirst().assertIsOn()
        compose.onNodeWithText("גבוהה").performClick()
        assertEquals(ContrastLevel.HIGH, level)
    }
}
