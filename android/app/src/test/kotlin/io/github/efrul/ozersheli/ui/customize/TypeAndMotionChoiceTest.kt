package io.github.efrul.ozersheli.ui.customize

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.FontChoice
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.SpacingDensity
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The appearance screen's font, density and motion (the design review, D12): what each choice sends. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class TypeAndMotionChoiceTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: CustomizeUiState, actions: CustomizeActions, scrollTo: String) {
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                CustomizeScreen(state = state.copy(dynamicColor = false), actions = actions)
            }
        }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToKey(scrollTo)
    }

    @Test
    fun aFontIsPickedByItsName() {
        var font: FontChoice? = null
        show(CustomizeUiState(font = FontChoice.HEEBO), CustomizeActions(onFont = { font = it }), "font")
        compose.onNodeWithText("Heebo · ברירת מחדל").assertIsSelected()
        compose.onNodeWithText("Rubik · מעוגל").assertIsNotSelected().performClick()
        assertEquals(FontChoice.RUBIK, font)
    }

    @Test
    fun densityIsOneOfThree() {
        var density: SpacingDensity? = null
        show(
            CustomizeUiState(density = SpacingDensity.DEFAULT),
            CustomizeActions(onDensity = {
                density = it
            }),
            "density",
        )
        compose.onNodeWithText("מרווחת").performClick()
        assertEquals(SpacingDensity.SPACIOUS, density)
    }

    @Test
    fun reducedMotionIsASwitch() {
        var reduced: Boolean? = null
        show(CustomizeUiState(reducedMotion = false), CustomizeActions(onReducedMotion = { reduced = it }), "motion")
        compose.onNodeWithText("הפחתת תנועה").assertIsOff().performClick()
        assertEquals(true, reduced)
    }

    @Test
    fun aPresetWithReducedMotionShowsItOn() {
        show(CustomizeUiState(reducedMotion = true), CustomizeActions(), "motion")
        compose.onNodeWithText("הפחתת תנועה").assertIsOn()
    }
}
