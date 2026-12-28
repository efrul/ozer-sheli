package io.github.efrul.ozersheli.ui.notes

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.SampleData
import io.github.efrul.ozersheli.screenshots.asDraft
import io.github.efrul.ozersheli.ui.common.Messages
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.lists.QUANTITY_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The page of a list, which is a note with rows (docs/design/screens.md §4): what is checked goes under a heading of its
 * own, rows are dragged by their handles and swiped away with undo, TalkBack moves them, they are added in the row under
 * them, they have quantities, and several are dealt with at once.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ListPageTest {
    @get:Rule
    val compose = createComposeRule()

    private var draft by mutableStateOf(SampleData.shopping.asDraft())

    /** What the page asked for that is not a change to the note itself. */
    private val asked = mutableListOf<String>()
    private lateinit var messages: Messages

    private val actions = object : NoteEditorActions {
        override fun change(transform: (NoteDraft) -> NoteDraft) {
            draft = transform(draft)
        }

        override fun changeRows(said: String, back: (NoteDraft) -> NoteDraft, transform: (NoteDraft) -> NoteDraft) {
            draft = transform(draft)
            messages.show(said, "ביטול") { draft = back(draft) }
        }

        override fun move(ids: Set<Long>, to: ListSummary) {
            asked += "move ${ids.sorted()} to ${to.name}"
        }

        override fun moveToNew(ids: Set<Long>, name: String) {
            asked += "move ${ids.sorted()} to a new $name"
        }

        override fun delete() {
            asked += "delete"
        }

        override fun share() {
            asked += "share"
        }

        override fun copy() {
            asked += "copy"
        }

        override fun archive(on: Boolean) {
            asked += "archive $on"
        }

        override fun dictate() {
            asked += "dictate"
        }

        override fun dictationIcon() {
            asked += "dictation icon"
        }
    }

    private fun show(adding: Boolean = false) = compose.setContent {
        val scope = rememberCoroutineScope()
        messages = remember { Messages(scope) }
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            NoteEditorScreen(
                draft = draft,
                actions = actions,
                now = SampleData.now,
                zone = SampleData.zone,
                otherLists = SampleData.summaries.drop(1),
                adding = adding,
            )
            OzerSnackbarHost(messages.host)
        }
    }

    private fun open() = draft.open.map { it.text }

    private fun done() = draft.done.map { it.text }

    private fun NoteDraft.row(text: String): NoteItem = items.first { it.text == text }

    /** A row of the list. The words of one with a quantity are not said by themselves: "2 חלב". */
    private fun row(text: String): SemanticsNodeInteraction = compose.onNodeWithText(text)

    private fun tool(name: String) = compose.onNodeWithContentDescription(name)

    private fun handle(at: Int) = compose.onAllNodesWithTag(ROW_HANDLE_TAG, useUnmergedTree = true)[at]

    private fun menu(item: String) {
        tool("עוד אפשרויות").performClick()
        compose.onNodeWithText(item).performClick()
        compose.waitForIdle()
    }

    private fun top(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

    private fun scrolled() = compose.onNode(hasScrollAction()).fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange].value()

    // What is checked.

    /** Asked for on 2026-12-28: what is checked goes down under "מסומנים", and the screen does not move with it. */
    @Test
    fun aCheckedItemGoesUnderTheCheckedOnes_andTheScreenStays() {
        draft = longList()
        show()
        val scrolling = compose.onNode(hasScrollAction())
        scrolling.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 700f) }
        compose.waitForIdle()
        val at = scrolled()
        assertTrue("it is scrolled", at > 0f)
        val before = top("פריט 14")
        row("פריט 15").performClick()
        compose.waitForIdle()
        assertEquals("where it was", at, scrolled())
        assertEquals("the row before it did not move", before, top("פריט 14"))
        assertEquals("the next one is in its place", before + rowHeight(), top("פריט 16"), 1f)
        compose.onNodeWithText("מסומנים (1)").assertExists()
        assertTrue(top("פריט 15") > top("מסומנים (1)"))
        assertTrue(top("מסומנים (1)") > top("פריט 30"))

        // Taking the check away puts it back in its place, and again nothing scrolls.
        draft = draft.check(setOf(draft.row("פריט 15").id), done = false)
        compose.waitForIdle()
        assertEquals(at, scrolled())
        assertEquals((1..30).map { "פריט $it" }, open())
        assertEquals(before + rowHeight(), top("פריט 15"), 1f)
        compose.onNodeWithText("מסומנים (1)").assertDoesNotExist()
    }

    private fun rowHeight() = top("פריט 14") - top("פריט 13")

    private fun longList() = NoteDraft(
        id = 7,
        title = "ציוד",
        loaded = true,
        checklist = true,
        items = (1..30).map { NoteItem(id = it.toLong(), noteId = 7, text = "פריט $it", position = it) },
    )

    @Test
    fun aTapChecksAnItem_andATapUnderTheCheckedOnesReturnsItToItsPlace() {
        show()
        row("לחם מחמצת").performClick()
        assertEquals(listOf("חלב", "עגבניות", "גבינה צהובה", "קפה"), open())
        assertEquals(listOf("לחם מחמצת", "ביצים", "תפוחים", "שמן זית"), done())
        row("לחם מחמצת").performClick()
        assertEquals(listOf("חלב", "לחם מחמצת", "עגבניות", "גבינה צהובה", "קפה"), open())
        assertEquals("nothing else is asked or said", emptyList<String>(), asked)
        compose.onNodeWithText("ביטול").assertDoesNotExist()
    }

    @Test
    fun allThatIsCheckedIsUncheckedAtOnce_andTheMessageUndoesIt() {
        show()
        tool("ביטול כל הסימונים").performScrollTo().performClick()
        assertEquals(emptyList<String>(), done())
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(listOf("ביצים", "תפוחים", "שמן זית"), done())
        // It is in the menu too.
        menu("ביטול כל הסימונים")
        assertEquals(emptyList<String>(), done())
    }

    @Test
    fun clearingTheCheckedOnesCanBeUndone() {
        show()
        compose.onNodeWithText("ניקוי המסומנים").performScrollTo().performClick()
        assertEquals(SampleData.shopping.items.filterNot { it.done }, draft.items)
        compose.onNodeWithText("הסרתי 3 פריטים").assertExists()
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(SampleData.shopping.items, draft.items)
    }

    // The order.

    @Test
    fun draggingTheHandleReordersTheItems() {
        show()
        // חלב, לחם מחמצת, עגבניות…: חלב is dragged down past the next row.
        handle(0).performTouchInput {
            down(center)
            repeat(8) { moveBy(Offset(0f, 18f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(MILK_DOWN, open())
        assertEquals("the checked ones keep their places", listOf("ביצים", "תפוחים", "שמן זית"), done())
        // Only the open ones are dragged.
        compose.onAllNodesWithTag(ROW_HANDLE_TAG, useUnmergedTree = true).assertCountEquals(5)
    }

    /** A finger that rests on the handle before it moves drags too: the long press that chooses is the row's. */
    @Test
    fun aLongPressOnTheHandleDrags() {
        show()
        handle(0).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("אחד נבחר").assertDoesNotExist()
        handle(0).performTouchInput {
            repeat(8) { moveBy(Offset(0f, 18f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(MILK_DOWN, open())
        compose.onNodeWithText("אחד נבחר").assertDoesNotExist()
    }

    @Test
    fun aTapOnTheHandleDoesNotCheckTheItem() {
        show()
        handle(0).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(SampleData.shopping.items, draft.items)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun talkBackMovesAndRemovesWithActions() {
        show()
        row("חלב").performCustomAccessibilityActionWithLabel("הזזה למטה")
        compose.waitForIdle()
        assertEquals(MILK_DOWN, open())
        row("שמן זית").performCustomAccessibilityActionWithLabel("הסרת „שמן זית”")
        compose.waitForIdle()
        assertEquals(listOf("ביצים", "תפוחים"), done())
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun afterAnItemIsChecked_theOtherRowsMoveInTheListAsItIsNow() {
        show()
        row("לחם מחמצת").performClick()
        compose.waitForIdle()
        row("חלב").performCustomAccessibilityActionWithLabel("הזזה למטה")
        compose.waitForIdle()
        assertEquals(listOf("עגבניות", "חלב", "גבינה צהובה", "קפה"), open())
        row("לחם מחמצת").performClick()
        compose.waitForIdle()
        assertEquals(listOf("עגבניות", "לחם מחמצת", "חלב", "גבינה צהובה", "קפה"), open())
    }

    // Taking out.

    @Test
    fun aSwipeRemovesAndTheMessagePutsItBack() {
        show()
        row("קפה").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(SampleData.shopping.items.filter { it.text != "קפה" }, draft.items)
        compose.onNodeWithText("הסרתי את „קפה”").assertExists()
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(SampleData.shopping.items, draft.items)
    }

    /** From the trial of 2026-12-27: the message stood over the end of the screen until its time was up. */
    @Test
    fun aSwipeTakesTheMessageAway() {
        show()
        row("קפה").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("ביטול").assertExists()
        compose.onNodeWithText("הסרתי את „קפה”").performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(40f, 0f)) }
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("ביטול").assertDoesNotExist()
        assertEquals(7, draft.items.size)
    }

    // Adding.

    @Test
    fun itemsAreAddedInTheRowUnderThem_whichStaysForTheNextOne() {
        show()
        val adds = tool("פריט חדש")
        tool("הוספת פריט").performClick()
        adds.assertIsFocused()
        adds.performTextInput("אורז")
        adds.performImeAction()
        adds.performTextInput("קמח, 2 סוכר")
        tool("הוספה").performClick()
        assertEquals(listOf("קפה", "אורז", "קמח", "סוכר"), open().takeLast(4))
        assertEquals("×2", draft.row("סוכר").quantity)
        adds.assertIsFocused()
        // It is over the checked ones.
        assertTrue(adds.fetchSemanticsNode().positionInRoot.y < top("מסומנים (3)"))
    }

    @Test
    fun aListOpenedToAddToItHasItsRowFocused() {
        show(adding = true)
        compose.waitForIdle()
        tool("פריט חדש").assertIsFocused()
    }

    @Test
    fun theMicrophoneIsInTheRowThatAdds_andInTheTools() {
        show()
        compose.onAllNodesWithContentDescription("הכתבה").let { all ->
            repeat(all.fetchSemanticsNodes().size) { all[it].performClick() }
            assertEquals(all.fetchSemanticsNodes().map { "dictate" }, asked)
            assertTrue("it is found in both", asked.size == 2)
        }
    }

    // Quantities.

    @Test
    fun aQuantityIsAtTheSideOfTheRow_andTalkBackSaysItFirst() {
        // The design review, D39: "חלב" with "×2", "עגבניות" with "1 ק״ג", and "ביצים" (checked) with "12". The
        // quantity itself is out of TalkBack's way (list_shopping.png shows it).
        show()
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true).assertCountEquals(3)
        compose.onNodeWithContentDescription("2 חלב", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("קילו עגבניות", useUnmergedTree = true).assertExists()
    }

    @Test
    fun anExistingItemGetsAQuantity() {
        show()
        tool("שינוי כמויות").performClick()
        tool("יותר „קפה”").performClick()
        assertEquals("×2", draft.row("קפה").quantity)
        tool("פחות „לחם מחמצת”").assertIsNotEnabled()
        tool("פחות „חלב”").performClick()
        assertEquals(null, draft.row("חלב").quantity)
        // A row is still checked by a tap on it.
        row("גבינה צהובה").performClick()
        assertTrue(draft.row("גבינה צהובה").done)
    }

    @Test
    fun theQuantityOfARowOpensItsPanel_whereAUnitIsChosen() {
        show()
        // "עגבניות", 1 ק״ג.
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true)[1].performClick()
        compose.onNodeWithText("גרם").performClick()
        tool("יותר „עגבניות”").performClick()
        compose.onNodeWithText("שמירה").performClick()
        assertEquals("150 גרם", draft.row("עגבניות").quantity)
    }

    @Test
    fun aQuantityIsTypedAsItIsSaid() {
        show()
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true)[1].performClick()
        tool("כמות").performTextReplacement("חצי קילו")
        compose.onNodeWithText("שמירה").performClick()
        assertEquals("0.5 ק״ג", draft.row("עגבניות").quantity)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun anItemIsRenamedInItsPanel() {
        show()
        row("קפה").performCustomAccessibilityActionWithLabel("שינוי השם והכמות")
        compose.waitForIdle()
        compose.onNode(hasText("קפה") and hasAnyAncestor(isDialog())).performTextReplacement("קפה טחון")
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(listOf("חלב", "לחם מחמצת", "עגבניות", "גבינה צהובה", "קפה טחון"), open())
    }

    // Several at once.

    @Test
    fun severalAreChosenByALongPress_andRemovedTogether() {
        show()
        row("חלב").performTouchInput { longClick() }
        row("קפה").performClick()
        compose.onNodeWithText("2 נבחרו").assertExists()
        // Nothing is added while choosing.
        tool("פריט חדש").assertDoesNotExist()
        tool("מחיקה").performClick()
        assertEquals(listOf("לחם מחמצת", "עגבניות", "גבינה צהובה"), open())
        compose.onNodeWithText("2 נבחרו").assertDoesNotExist()
        compose.onNodeWithText("הסרתי שני פריטים").assertExists()
        compose.onNodeWithText("ביטול").performClick()
        compose.waitForIdle()
        assertEquals(SampleData.shopping.items, draft.items)
    }

    @Test
    fun severalAreCheckedTogether_andUncheckedTogether() {
        show()
        row("חלב").performTouchInput { longClick() }
        row("קפה").performClick()
        tool("סימון").performClick()
        assertEquals(listOf("חלב", "קפה", "ביצים", "תפוחים", "שמן זית"), done())
        row("ביצים").performTouchInput { longClick() }
        row("חלב").performClick()
        tool("ביטול הסימון").performClick()
        assertEquals(listOf("קפה", "תפוחים", "שמן זית"), done())
    }

    @Test
    fun takingOutTheLastChosenOneEndsTheChoice() {
        show()
        row("חלב").performTouchInput { longClick() }
        row("חלב").performClick()
        tool("פריט חדש").assertExists()
        assertEquals(SampleData.shopping.items, draft.items)
        row("חלב").performClick()
        assertTrue(draft.row("חלב").done)
    }

    @Test
    fun allAreChosenByATool_andMovedToAnotherListOrToANewOne() {
        show()
        tool("בחירת כמה פריטים").performClick()
        compose.onNodeWithText("בחירת פריטים").assertExists()
        tool("העברה לרשימה אחרת").assertIsNotEnabled()
        tool("בחירת הכול").performClick()
        compose.onNodeWithText("8 נבחרו").assertExists()
        tool("העברה לרשימה אחרת").performClick()
        compose.onNode(hasText("משימות לבית") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("move [1, 2, 3, 4, 5, 6, 7, 8] to משימות לבית"), asked)
        compose.onNodeWithText("8 נבחרו").assertDoesNotExist()
    }

    // The whole list: what a note has, a list has too.

    @Test
    fun theMenuHasAllThatIsDoneToTheWholeList() {
        show()
        listOf(
            "שיתוף" to "share",
            "יצירת עותק" to "copy",
            "העברה לארכיון" to "archive true",
            "אייקון להכתבה, למסך הבית" to "dictation icon",
            "מחיקה" to "delete",
        ).forEach { (item, does) ->
            menu(item)
            assertEquals(item, does, asked.last())
        }
        menu("שינוי שם")
        compose.onNodeWithText("קניות").assertIsFocused()
    }

    @Test
    fun aListIsPinned_colored_labeledAndRemindsLikeANote() {
        show()
        tool("ביטול ההצמדה").performClick()
        assertEquals(false, draft.pinned)
        tool("צבע").performClick()
        tool("צבע: צהוב").performClick()
        assertEquals("yellow", draft.color)
        tool("תזכורת").assertExists()
        menu("תוויות")
        compose.onNodeWithContentDescription("תווית חדשה").assertExists()
    }

    /** The rows of a list are written in like lines, by a tool: a tap only checks. */
    @Test
    fun theRowsAreWrittenInByATool() {
        show()
        tool("כתיבה בשורות").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("חלב").assertIsFocused()
        compose.onNodeWithText("חלב").performTextInput(" טרי")
        assertEquals("חלב טרי", draft.items.first().text)
        assertEquals("×2", draft.items.first().quantity)
    }

    @Test
    fun aListBecomesATextAndAListAgain() {
        show()
        menu("בלי רשימת סימון")
        assertEquals(false, draft.checklist)
        assertEquals("2 חלב", draft.body.lines().first())
        tool("רשימת סימון").performClick()
        assertEquals(listOf("חלב", "לחם מחמצת", "עגבניות"), open().take(3))
        assertEquals("×2", draft.items.first().quantity)
    }

    /** A small phone, like the Mini's 480x854: every tool is whole and in the screen, and the menu has the others. */
    @Test
    @Config(qualifiers = "he-rIL-ldrtl-w320dp-h569dp-hdpi")
    fun onASmallScreenTheToolsFit() {
        show()
        val tools = listOf("שינוי כמויות", "בחירת כמה פריטים", "כתיבה בשורות", "הוספת פריט")
        val width = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot.right
        tools.forEach { name ->
            val at = tool(name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(
                "$name: $at",
                at.left >= 0f && at.right <= width && at.width >= with(compose.density) { 40.dp.toPx() },
            )
        }
        tool("צבע").assertDoesNotExist()
        menu("צבע")
        tool("צבע: צהוב").performClick()
        assertEquals("yellow", draft.color)
    }

    private companion object {
        /** The open items of [SampleData.shopping] after the first, "חלב", goes one down. */
        val MILK_DOWN = listOf("לחם מחמצת", "חלב", "עגבניות", "גבינה צהובה", "קפה")
    }
}
