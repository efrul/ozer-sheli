package io.github.efrul.ozersheli.ui.lists

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasNoClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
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

/**
 * A list's rows (docs/design/screens.md §6): drag by the handle to reorder, swipe to remove with undo, TalkBack moves,
 * adding in the row at the end, quantities, and what is done to several at once.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ListDetailTest {
    @get:Rule
    val compose = createComposeRule()

    private val reordered = mutableListOf<List<Long>>()
    private val removed = mutableListOf<ListItem>()
    private val restored = mutableListOf<ListItem>()

    /** What was done, as "added חלב" and the like, in order. */
    private val did = mutableListOf<String>()

    private var state by mutableStateOf(
        ListUiState(SampleData.shopping, SampleData.otherLists.map { it.list }, loading = false),
    )

    private fun names(items: List<ListItem>) = items.joinToString("+") { it.text }

    private fun show() {
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                ListScreen(
                    state = state,
                    actions = ListActions(
                        onAdd = { did += "added $it" },
                        onAddShown = { state = state.copy(adding = false) },
                        onToggle = { did += "toggled ${it.text}" },
                        onCheck = { items, done -> did += (if (done) "checked " else "unchecked ") + names(items) },
                        onRemove = { removed += it },
                        onRestore = { restored += it },
                        onStep = { item, up -> did += (if (up) "more " else "less ") + item.text },
                        onSave = { did += "saved ${it.quantity} ${it.text}" },
                        onMove = { items, to -> did += "moved ${names(items)} to $to" },
                        onMoveToNew = { items, name -> did += "moved ${names(items)} to $name" },
                        onPutBack = { did += "put back ${names(it)}" },
                        onReorder = { _, ids -> reordered += ids },
                    ),
                )
            }
        }
    }

    @Test
    fun draggingTheHandleReordersTheItems() {
        show()
        // חלב (1), לחם מחמצת (2), עגבניות (3)…: חלב is dragged down past the next row.
        compose.onAllNodesWithTag(DRAG_HANDLE_TAG, useUnmergedTree = true)[0].performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 18f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(MILK_DOWN), reordered)
    }

    /** A finger that rests on the handle before it moves drags too: the long press that chooses is the row's. */
    @Test
    fun aLongPressOnTheHandleDrags() {
        show()
        val handle = compose.onAllNodesWithTag(DRAG_HANDLE_TAG, useUnmergedTree = true)[0]
        handle.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("אחד נבחר").assertDoesNotExist()
        handle.performTouchInput {
            repeat(10) { moveBy(Offset(0f, 18f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(MILK_DOWN), reordered)
        compose.onNodeWithText("אחד נבחר").assertDoesNotExist()
    }

    @Test
    fun aTapOnTheHandleDoesNotCheckTheItem() {
        show()
        compose.onAllNodesWithTag(DRAG_HANDLE_TAG, useUnmergedTree = true)[0].performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), did)
        assertEquals(emptyList<List<Long>>(), reordered)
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
        assertEquals(listOf(MILK_DOWN), reordered)
        compose.onNodeWithText("שמן זית").performCustomAccessibilityActionWithLabel("הסרת „שמן זית”")
        assertEquals(listOf("שמן זית"), removed.map { it.text })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun afterAnItemIsChecked_theOtherRowsMoveInTheListAsItIsNow() {
        // The database reads all the items again. The rows that did not change do not run again, so what they do has to
        // look at the list when it is used.
        show()
        val checked = SampleData.shopping.items.map { it.copy(done = it.done || it.text == "לחם מחמצת") }
        state = state.copy(current = SampleData.shopping.copy(items = checked))
        compose.waitForIdle()
        compose.onNodeWithText("חלב").performCustomAccessibilityActionWithLabel("הזזה למטה")
        assertEquals(listOf(MILK_DOWN), reordered)
        compose.waitForIdle()
        compose.onNodeWithText("לחם מחמצת").performCustomAccessibilityActionWithLabel("הזזה למטה")
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L), reordered.last())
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

    /** From the trial of 2026-12-27: what was checked went down to a folded group at the end, and out of sight. */
    @Test
    fun aCheckedItemStaysInItsPlace() {
        show()
        fun places() = SampleData.shopping.items.map { item ->
            val said = if (item.quantity ==
                null
            ) {
                hasText(item.text)
            } else {
                hasContentDescription(item.text, substring = true)
            }
            compose.onNode(said and hasNoClickAction(), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        }
        val before = places()
        assertEquals(before.sorted(), before)
        val checked = SampleData.shopping.items.map { it.copy(done = it.done || it.text == "לחם מחמצת") }
        state = state.copy(current = SampleData.shopping.copy(items = checked))
        compose.waitForIdle()
        assertEquals(before, places())
        compose.onNodeWithText("סומנו (4)").assertExists()
        state = state.copy(current = SampleData.shopping.copy(items = checked.map { it.copy(done = true) }))
        compose.waitForIdle()
        assertEquals(before, places())
        compose.onNodeWithText("הכול סומן").assertExists()
    }

    /** From the trial of 2026-12-27: the message stood over the end of the screen until its time was up. */
    @Test
    fun aSwipeTakesTheMessageAway() {
        show()
        compose.onNodeWithText("קפה").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("ביטול").assertExists()
        compose.onNodeWithText("הסרתי את „קפה”").performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(40f, 0f)) }
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("ביטול").assertDoesNotExist()
        assertEquals(emptyList<ListItem>(), restored)
    }

    @Test
    fun itemsAreAddedInTheRowAtTheEnd_whichStaysForTheNextOne() {
        show()
        val row = compose.onNodeWithContentDescription("פריט חדש")
        compose.onNodeWithContentDescription("הוספת פריט").performClick()
        row.assertIsFocused()
        row.performTextInput("אורז")
        row.performImeAction()
        row.performTextInput("קמח, סוכר")
        compose.onNodeWithContentDescription("הוספה").performClick()
        assertEquals(listOf("added אורז", "added קמח, סוכר"), did)
        row.assertIsFocused()
    }

    @Test
    fun aListOpenedToAddToItHasItsRowFocused() {
        show()
        state = state.copy(adding = true)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("פריט חדש").assertIsFocused()
        assertEquals(false, state.adding)
    }

    @Test
    fun anExistingItemGetsAQuantity() {
        show()
        compose.onNodeWithContentDescription("שינוי כמויות").performClick()
        compose.onNodeWithContentDescription("יותר „קפה”").performClick()
        compose.onNodeWithContentDescription("פחות „קפה”").assertIsNotEnabled()
        compose.onNodeWithContentDescription("פחות „חלב”").performClick()
        assertEquals(listOf("more קפה", "less חלב"), did)
        // A row is still checked by a tap on it.
        compose.onNodeWithText("קפה").performClick()
        assertEquals("toggled קפה", did.last())
    }

    @Test
    fun theQuantityOfARowOpensItsPanel_whereAUnitIsChosen() {
        show()
        // "עגבניות", 1 ק״ג.
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true)[1].performClick()
        compose.onNodeWithText("גרם").performClick()
        compose.onNodeWithContentDescription("יותר „עגבניות”").performClick()
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(listOf("saved 150 גרם עגבניות"), did)
    }

    @Test
    fun aQuantityIsTypedAsItIsSaid() {
        show()
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true)[1].performClick()
        compose.onNodeWithContentDescription("כמות").performTextReplacement("חצי קילו")
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(listOf("saved 0.5 ק״ג עגבניות"), did)
    }

    @Test
    fun severalAreChosenByALongPress_andRemovedTogether() {
        show()
        compose.onNodeWithText("חלב").performTouchInput { longClick() }
        compose.onNodeWithText("קפה").performClick()
        compose.onNodeWithText("2 נבחרו").assertExists()
        // Nothing is added while choosing.
        compose.onNodeWithContentDescription("פריט חדש").assertDoesNotExist()
        compose.onNodeWithContentDescription("מחיקה").performClick()
        assertEquals(listOf("חלב", "קפה"), removed.map { it.text })
        compose.onNodeWithText("2 נבחרו").assertDoesNotExist()
        compose.onNodeWithText("הסרתי שני פריטים").assertExists()
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(listOf("חלב", "קפה"), restored.map { it.text })
        assertEquals(emptyList<String>(), did)
    }

    @Test
    fun takingOutTheLastChosenOneEndsTheChoice() {
        show()
        compose.onNodeWithText("חלב").performTouchInput { longClick() }
        compose.onNodeWithText("חלב").performClick()
        // The page is called by the name of its list.
        compose.onNodeWithText("קניות").assertExists()
        compose.onNodeWithText("חלב").performClick()
        assertEquals(listOf("toggled חלב"), did)
    }

    @Test
    fun allAreChosenByATool_andMovedToAnotherList() {
        show()
        compose.onNodeWithContentDescription("בחירת כמה פריטים").performClick()
        compose.onNodeWithText("בחירת פריטים").assertExists()
        compose.onNodeWithContentDescription("העברה לרשימה אחרת").assertIsNotEnabled()
        compose.onNodeWithContentDescription("בחירת הכול").performClick()
        compose.onNodeWithText("8 נבחרו").assertExists()
        compose.onNodeWithContentDescription("העברה לרשימה אחרת").performClick()
        val other = SampleData.otherLists.first().list
        compose.onNode(hasText(other.name) and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("moved ${names(SampleData.shopping.items)} to ${other.id}"), did)
        compose.onNodeWithText("העברתי ל„${other.name}”").assertExists()
    }

    @Test
    fun allThatIsCheckedIsUncheckedAtOnce_andTheSnackbarUndoesIt() {
        show()
        compose.onNodeWithContentDescription("ביטול כל הסימונים").performClick()
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        val done = names(SampleData.shopping.done)
        assertEquals(listOf("unchecked $done", "put back $done"), did)
    }

    @Test
    fun clearingTheCheckedOnesCanBeUndone() {
        show()
        compose.onNodeWithText("ניקוי המסומנים").performClick()
        assertEquals(SampleData.shopping.done, removed)
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(SampleData.shopping.done, restored)
    }

    private companion object {
        /** The items of [SampleData.shopping] after the first, "חלב", goes one down; the checked ones have places too. */
        val MILK_DOWN = listOf(2L, 1L, 3L, 4L, 5L, 6L, 7L, 8L)
    }
}
