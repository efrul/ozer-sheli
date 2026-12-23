package io.github.efrul.ozersheli.ui.home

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
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "המסך הראשי" in the settings: the order of the dashboard's sections, which are shown, and what is in them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class HomeSetupTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(layout: HomeLayout, actions: HomeSetupActions) {
        val quick = listOf(ActionCatalog.torch, ActionCatalog.note)
        val state = HomeSetupUiState(layout, quick, listOf(HomeStat.BATTERY), loading = false)
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                HomeSetupScreen(state, actions)
            }
        }
    }

    @Test
    fun aSwitchShowsOrHidesASection() {
        var change: Pair<HomeSection, Boolean>? = null
        show(
            HomeLayout(hidden = setOf(HomeSection.AUTOMATIONS)),
            HomeSetupActions(onShown = { section, shown -> change = section to shown }),
        )
        compose.onNodeWithText("אוטומציות").assertIsOff()
        compose.onNodeWithText("פתקים").assertIsOn().performClick()
        assertEquals(HomeSection.NOTES to false, change)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun talkBackMovesASectionUpOrDown() {
        var order: List<HomeSection>? = null
        show(HomeLayout(), HomeSetupActions(onOrder = { order = it }))
        compose.onNodeWithText("רשימות").performCustomAccessibilityActionWithLabel("הזזה למעלה")
        assertEquals(
            listOf(
                HomeSection.SUGGESTED,
                HomeSection.QUICK,
                HomeSection.LISTS,
                HomeSection.UPCOMING,
                HomeSection.NOTES,
                HomeSection.STATS,
                HomeSection.AUTOMATIONS,
            ),
            order,
        )
        compose.onNodeWithText("אוטומציות").assert(noAction("הזזה למטה"))
    }

    @Test
    fun theHandleDragsASectionDown() {
        var order: List<HomeSection>? = null
        show(HomeLayout(), HomeSetupActions(onOrder = { order = it }))
        compose.onNodeWithTag(HOME_HANDLE_TAG + HomeSection.SUGGESTED.name).performTouchInput { down(center) }
        // Two rows down, a little at a time: the section passes "גישה מהירה" and "הבא בתור".
        repeat(8) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, 17.dp.toPx())) }
            compose.waitForIdle()
        }
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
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

    @Test
    fun whatIsInEachPartOpensFromHere() {
        var suggestions = 0
        var stats: List<HomeStat>? = null
        show(HomeLayout(), HomeSetupActions(onSuggestions = { suggestions++ }, onStats = { stats = it }))
        compose.onNodeWithText("מה להציע, ומתי").performScrollTo().performClick()
        assertEquals(1, suggestions)
        compose.onNode(contentRow("נתונים")).performScrollTo().performClick()
        compose.onNodeWithText("הדף היומי").performScrollTo().performClick()
        assertEquals(listOf(HomeStat.BATTERY, HomeStat.DAF_YOMI), stats)
    }

    /** The row of a section under "מה יש בכל חלק", which is a button; in the order it is a switch. */
    private fun contentRow(title: String) = SemanticsMatcher("the button \"$title\"") { node ->
        SemanticsActions.OnClick in node.config &&
            SemanticsProperties.ToggleableState !in node.config &&
            node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                ?.any { it.text == title } == true
    }

    private fun noAction(label: String) = SemanticsMatcher("has no \"$label\"") { node ->
        node.config.getOrElseNullable(SemanticsActions.CustomActions) { null }?.none { it.label == label } ?: true
    }
}
