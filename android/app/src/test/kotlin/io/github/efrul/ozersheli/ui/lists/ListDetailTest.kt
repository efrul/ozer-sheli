package io.github.efrul.ozersheli.ui.lists

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.SampleData
import io.github.efrul.ozersheli.ui.common.AddBarUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A list's rows (the design review, D9): drag by the handle to reorder, swipe to remove with undo, TalkBack moves. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ListDetailTest {
    @get:Rule
    val compose = createComposeRule()

    private val reordered = mutableListOf<List<Long>>()
    private val removed = mutableListOf<ListItem>()
    private val restored = mutableListOf<ListItem>()

    private val toggled = mutableListOf<ListItem>()

    private var shopping by mutableStateOf(SampleData.shopping)

    private fun show(cards: Boolean = false) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            ListsScreen(
                state = ListsUiState(
                    listOf(shopping),
                    shopping,
                    asCards = cards,
                    loading = false,
                ),
                actions = ListsActions(
                    onToggle = { toggled += it },
                    onRemove = { removed += it },
                    onRestore = { restored += it },
                    onReorder = { _, ids -> reordered += ids },
                ),
                add = AddBarUi(),
                onAddEvent = {},
            )
        }
    }

    @Test
    fun draggingTheHandleReordersTheOpenItems() {
        show()
        // חלב (1), לחם מחמצת (2), עגבניות (3)…: חלב is dragged down past the next row.
        compose.onAllNodesWithTag(DRAG_HANDLE_TAG, useUnmergedTree = true)[0].performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 18f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(listOf(2L, 1L, 3L, 4L, 5L)), reordered)
    }

    @Test
    fun aSwipeRemovesAndTheSnackbarPutsItBack() {
        show()
        compose.onNodeWithText("קפה").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf("קפה"), removed.map { it.text })
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(listOf("קפה"), restored.map { it.text })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun talkBackMovesAndRemovesWithActions() {
        show()
        compose.onNodeWithText("חלב").performCustomAccessibilityActionWithLabel("הזזה למטה")
        assertEquals(listOf(listOf(2L, 1L, 3L, 4L, 5L)), reordered)
        showChecked()
        compose.onNodeWithText("שמן זית").performCustomAccessibilityActionWithLabel("הסרת „שמן זית”")
        assertEquals(listOf("שמן זית"), removed.map { it.text })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun afterAnItemIsChecked_theOtherRowsMoveInTheListAsItIsNow() {
        // The database reads all the items again. The rows that did not change do not run again, so what they do has to
        // look at the list when it is used.
        show()
        shopping = shopping.copy(items = shopping.items.map { it.copy(done = it.done || it.text == "לחם מחמצת") })
        compose.waitForIdle()
        compose.onNodeWithText("חלב").performCustomAccessibilityActionWithLabel("הזזה למטה")
        assertEquals(listOf(listOf(3L, 1L, 4L, 5L)), reordered)
        compose.waitForIdle()
        compose.onNodeWithText("עגבניות").performCustomAccessibilityActionWithLabel("הזזה למטה")
        assertEquals(listOf(1L, 3L, 4L, 5L), reordered.last())
    }

    @Test
    fun aQuantityIsAtTheSideOfTheRow_andTalkBackSaysItFirst() {
        // The design review, D39: "חלב" with "×2", "עגבניות" with "1 ק״ג", and "ביצים" (checked) with "12". The
        // quantity itself is out of TalkBack's way (list_shopping.png shows it).
        show()
        showChecked()
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true).assertCountEquals(3)
        compose.onNodeWithContentDescription("2 חלב", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("קילו עגבניות", useUnmergedTree = true).assertExists()
    }

    /** The checked items are folded under their header until it is tapped. */
    private fun showChecked() {
        compose.onNodeWithText("סומנו (", substring = true).performClick()
        compose.waitForIdle()
    }

    @Test
    fun theCheckedItemsAreHiddenUntilTheirHeaderIsTapped() {
        show()
        compose.onNodeWithText("ביצים").assertDoesNotExist()
        showChecked()
        compose.onNodeWithText("ביצים").assertExists()
        compose.onNodeWithText("ניקוי המסומנים").assertExists()
    }

    @Test
    fun anItemIsCheckedInItsCard_andTheSnackbarUndoesIt() {
        show(cards = true)
        compose.onNodeWithText("קפה").performClick()
        compose.waitForIdle()
        assertEquals(listOf("קפה" to false), toggled.map { it.text to it.done })
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(listOf("קפה" to false, "קפה" to true), toggled.map { it.text to it.done })
    }
}
