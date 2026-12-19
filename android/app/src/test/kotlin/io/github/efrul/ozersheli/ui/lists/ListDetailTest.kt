package io.github.efrul.ozersheli.ui.lists

import android.app.Application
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

    private fun show() = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            ListDetailScreen(
                state = ListDetailUiState(list = SampleData.shopping, loading = false),
                add = ListAddUi(),
                onAddEvent = {},
                onToggle = {},
                onRemove = { removed += it },
                onClearDone = {},
                onRename = {},
                onPin = {},
                onDelete = {},
                onBack = {},
                onReorder = { reordered += it },
                onRestore = { restored += it },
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
        compose.onNodeWithText("שמן זית").performCustomAccessibilityActionWithLabel("הסרת „שמן זית”")
        assertEquals(listOf("שמן זית"), removed.map { it.text })
    }

    @Test
    fun aQuantityIsAtTheSideOfTheRow_andTalkBackSaysItFirst() {
        // The design review, D39: "חלב" with "×2", "עגבניות" with "1 ק״ג", and "ביצים" (checked) with "12". The
        // quantity itself is out of TalkBack's way (list_shopping.png shows it).
        show()
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true).assertCountEquals(3)
        compose.onNodeWithContentDescription("2 חלב", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("קילו עגבניות", useUnmergedTree = true).assertExists()
    }
}
