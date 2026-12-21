package io.github.efrul.ozersheli.ui.customize

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "סדר הלוח" on the appearance screen (the design review, D12): moving and hiding the dashboard's sections. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class HomeOrderTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(layout: HomeLayout, actions: CustomizeActions) {
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                CustomizeScreen(state = CustomizeUiState(dynamicColor = false, homeLayout = layout), actions = actions)
            }
        }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToKey("home")
    }

    @Test
    fun aSwitchShowsOrHidesASection() {
        var change: Pair<HomeSection, Boolean>? = null
        show(
            HomeLayout(hidden = setOf(HomeSection.STATS)),
            CustomizeActions(onHomeSectionShown = { s, on ->
                change =
                    s to on
            }),
        )
        compose.onNodeWithText("נתונים").assertIsOff()
        compose.onNodeWithText("פתקים").assertIsOn().performClick()
        assertEquals(HomeSection.NOTES to false, change)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun talkBackMovesASectionUpOrDown() {
        var order: List<HomeSection>? = null
        show(HomeLayout(), CustomizeActions(onHomeOrder = { order = it }))
        compose.onNodeWithText("גישה מהירה").performCustomAccessibilityActionWithLabel("הזזה למעלה")
        assertEquals(
            listOf(
                HomeSection.QUICK,
                HomeSection.SUGGESTED,
                HomeSection.UPCOMING,
                HomeSection.LISTS,
                HomeSection.NOTES,
                HomeSection.STATS,
                HomeSection.AUTOMATIONS,
            ),
            order,
        )
        compose.onNodeWithText("גישה מהירה").assert(noAction("הזזה למעלה"))
        compose.onNodeWithText("אוטומציות").assert(noAction("הזזה למטה"))
    }

    @Test
    fun theHandleDragsASectionDown() {
        var order: List<HomeSection>? = null
        show(HomeLayout(), CustomizeActions(onHomeOrder = { order = it }))
        compose.onNodeWithTag(HOME_HANDLE_TAG + HomeSection.SUGGESTED.name).performTouchInput {
            // Two rows down: the section passes "גישה מהירה" and "הבא בתור".
            swipe(start = center, end = Offset(center.x, center.y + height * 2.2f), durationMillis = 600)
        }
        assertEquals(
            listOf(
                HomeSection.QUICK,
                HomeSection.UPCOMING,
                HomeSection.SUGGESTED,
                HomeSection.LISTS,
                HomeSection.NOTES,
                HomeSection.STATS,
                HomeSection.AUTOMATIONS,
            ),
            order,
        )
    }

    private fun noAction(label: String) = SemanticsMatcher("has no \"$label\"") { node ->
        node.config.getOrElseNullable(SemanticsActions.CustomActions) { null }?.none { it.label == label } ?: true
    }
}
