package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The dashboard is put in order on itself, as a phone's home screen is: a long press, and a drag (screens.md §1). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ArrangeHomeTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf(HomeUiState(loading = false))
    private val orders = mutableListOf<List<HomeSection>>()
    private val quick = mutableListOf<List<String>>()
    private val stats = mutableListOf<List<HomeStat>>()

    private fun show(vararg sections: HomeSection) {
        state = state.copy(layout = homeOf(*sections))
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                HomeScreen(
                    state = state,
                    assistant = AssistantUiState(),
                    level = { 0f },
                    actions = HomeActions(
                        onSetOrder = {
                            orders += it
                            state = state.copy(layout = state.layout.copy(order = it))
                        },
                        onShowSection = { section, shown ->
                            val hidden = if (shown) state.layout.hidden - section else state.layout.hidden + section
                            state = state.copy(layout = state.layout.copy(hidden = hidden))
                        },
                        onSetQuick = { ids ->
                            quick += ids
                            state = state.copy(quick = ids.mapNotNull(ActionCatalog::find))
                        },
                        onSetStats = {
                            stats += it
                            state = state.copy(stats = it)
                        },
                    ),
                    onAssistantEvent = {},
                )
            }
        }
    }

    private fun hold(text: String) {
        compose.onNodeWithText(text).assertIsDisplayed().performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
        }
        compose.waitForIdle()
    }

    /** The finger moves on by [x] and [y], wherever it is now, a little at a time. */
    private fun drag(x: Dp = 0.dp, y: Dp = 0.dp) {
        repeat(STEPS) {
            compose.onRoot().performTouchInput { moveBy(Offset(x.toPx() / STEPS, y.toPx() / STEPS)) }
            compose.waitForIdle()
        }
    }

    private fun lift() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    /** How far the middle of the tile [to] is from that of [from]. */
    private fun way(from: String, to: String): Pair<Dp, Dp> {
        val a = compose.onNodeWithText(from).fetchSemanticsNode().boundsInRoot.center
        val b = compose.onNodeWithText(to).fetchSemanticsNode().boundsInRoot.center
        return with(compose.density) { (b.x - a.x).toDp() to (b.y - a.y).toDp() }
    }

    @Test
    fun aSectionHeldLongIsDraggedToItsPlace() {
        show(HomeSection.UPCOMING, HomeSection.NOTES_AND_LISTS, HomeSection.STATS)
        hold("הבא בתור")
        // All of the sections are rows now, the one that was pressed under the finger.
        compose.onNodeWithText("סיום").assertIsDisplayed()
        drag(y = ROW * 2)
        lift()
        assertEquals(
            listOf(HomeSection.NOTES_AND_LISTS, HomeSection.STATS, HomeSection.UPCOMING),
            orders.single().take(3),
        )
        // The order stays open for the next one, until it is closed.
        hold("נתונים")
        drag(y = -ROW)
        lift()
        assertEquals(
            listOf(HomeSection.STATS, HomeSection.NOTES_AND_LISTS, HomeSection.UPCOMING),
            orders.last().take(3),
        )
        compose.onNodeWithText("סיום").performClick()
        compose.onNodeWithText("סיום").assertDoesNotExist()
        val stats = compose.onNodeWithText("נתונים").fetchSemanticsNode().boundsInRoot.top
        val notes = compose.onNodeWithText("פתקים ורשימות").fetchSemanticsNode().boundsInRoot.top
        assertTrue("the stats are above the notes", stats < notes)
    }

    @Test
    fun heldAndLetGoItOnlyOpensTheOrder() {
        show(HomeSection.UPCOMING, HomeSection.NOTES_AND_LISTS)
        hold("פתקים ורשימות")
        lift()
        compose.onNodeWithText("סיום").assertIsDisplayed()
        assertEquals(emptyList<List<HomeSection>>(), orders)
        compose.onNodeWithTag(HOME_HANDLE_TAG + HomeSection.NOTES_AND_LISTS.name).assertIsDisplayed()
    }

    /** Held where the title of the order is, it is as near to the finger as it can be seen, and drags from there. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun aSectionHeldAtTheTopOfTheScreenStaysInSight() {
        show(
            HomeSection.UPCOMING,
            HomeSection.NOTES_AND_LISTS,
            HomeSection.AUTOMATIONS,
            HomeSection.QUICK,
            HomeSection.STATS,
        )
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToKey("notes_and_lists")
        val finger = compose.onNodeWithText("פתקים ורשימות").fetchSemanticsNode().boundsInRoot.center.y
        hold("פתקים ורשימות")
        val hint = compose.onNodeWithText("גוררים כל חלק", substring = true).fetchSemanticsNode().boundsInRoot.bottom
        fun row() = compose.onNodeWithText("פתקים ורשימות").fetchSemanticsNode().boundsInRoot
        assertTrue("the finger is over the title", finger < hint)
        assertTrue("the row is under it", row().top >= hint)
        assertEquals("nothing moved yet", emptyList<List<HomeSection>>(), orders)
        drag(y = ROW)
        lift()
        assertEquals(
            listOf(HomeSection.UPCOMING, HomeSection.AUTOMATIONS, HomeSection.NOTES_AND_LISTS),
            orders.single().take(3),
        )
    }

    @Test
    fun theButtonAtTheEndOpensItToo_andASwitchHidesASection() {
        show(HomeSection.UPCOMING, HomeSection.NOTES_AND_LISTS, HomeSection.STATS)
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToKey("arrange")
        compose.onNodeWithText("סידור המסך הראשי").performClick()
        compose.onNodeWithText("נתונים").assertIsOn().performClick()
        compose.onNodeWithText("סיום").performClick()
        compose.onNodeWithText("נתונים").assertDoesNotExist()
        assertEquals(true, HomeSection.STATS in state.layout.hidden)
    }

    @Test
    fun aTileOfQuickAccessIsDraggedToAnotherPlace() {
        state = state.copy(quick = listOf(ActionCatalog.torch, ActionCatalog.note, ActionCatalog.bluetooth))
        show(HomeSection.QUICK)
        val (x, y) = way("פנס", "בלוטות׳")
        hold("פנס")
        drag(x, y)
        lift()
        assertEquals(
            listOf(ActionCatalog.NOTE, ActionCatalog.BLUETOOTH, ActionCatalog.torch.id),
            quick.single(),
        )
        assertEquals("the section stays where it is", emptyList<List<HomeSection>>(), orders)
    }

    @Test
    fun aTileOfTheStatsIsDraggedToAnotherPlace() {
        state = state.copy(stats = listOf(HomeStat.BATTERY, HomeStat.STORAGE, HomeStat.NOTES, HomeStat.LIST_ITEMS))
        show(HomeSection.STATS)
        val (x, y) = way("סוללה", "אחסון בשימוש")
        hold("סוללה")
        drag(x, y)
        lift()
        assertEquals(
            listOf(HomeStat.STORAGE, HomeStat.BATTERY, HomeStat.NOTES, HomeStat.LIST_ITEMS),
            stats.single(),
        )
    }

    @Test
    fun aTileHeldAndLetGoOpensWhatEditsThem() {
        state = state.copy(quick = listOf(ActionCatalog.torch, ActionCatalog.note))
        show(HomeSection.QUICK)
        hold("פנס")
        lift()
        compose.onNodeWithText("עד שמונה. הסדר משתנה בגרירה.").assertIsDisplayed()
        assertEquals(emptyList<List<String>>(), quick)
    }

    private companion object {
        const val STEPS = 6

        /** A row of a section, with the gap under it. */
        val ROW = 63.dp
    }
}
