package io.github.efrul.ozersheli.ui.calendar

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The calendar turns with the finger (docs/design/screens.md §14): months, weeks when the month is folded, and the days
 * under it. As in a Hebrew book, a swipe to the right goes on.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class CalendarTurnsTest {
    @get:Rule
    val compose = createComposeRule()

    private val dates = HebrewDates()
    private val today = LocalDate.of(2026, 12, 20)
    private var basis by mutableStateOf(MonthBasis.GREGORIAN)
    private var anchor by mutableStateOf(today)
    private var selected by mutableStateOf(today)
    private val zmanim = mutableListOf<LocalDate>()

    /** As the calendar's destination does, without what is on the days. */
    private val actions = object : CalendarActions {
        override fun move(months: Int) {
            anchor = CalendarModel.move(basis, anchor, months)
            selected = if (today in CalendarModel.range(basis, anchor)) today else anchor
        }

        override fun today() {
            anchor = today
            selected = today
        }

        override fun basis(basis: MonthBasis) {
            this@CalendarTurnsTest.basis = basis
            anchor = selected
        }

        override fun select(date: LocalDate) {
            selected = date
            if (date !in CalendarModel.range(basis, anchor)) anchor = date
        }

        override fun add() = Unit

        override fun open(entry: DayEntry) = Unit

        override fun zmanim() {
            zmanim += selected
        }

        override fun settings() = Unit
    }

    private fun show() = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            CalendarScreen(
                view = CalendarView(
                    month = CalendarModel.month(basis, anchor, dates),
                    selected = selected,
                    today = today,
                    entries = { listOf(DayEntry("משהו ביום ${it.dayOfMonth}", EntrySource.OURS)) },
                    dates = dates,
                ),
                actions = actions,
                onBack = {},
            )
        }
    }

    /** Swipes over the tile of [date]. */
    private fun swipe(date: LocalDate, how: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithContentDescription("${date.dayOfMonth} ב${monthName(date)}", substring = true)
            .performTouchInput(how)
        compose.waitForIdle()
    }

    /** From the middle of a tile, a third of the screen to the right or to the left. */
    private fun TouchInjectionScope.turn(by: Float) {
        down(center)
        repeat(10) { moveBy(Offset(by, 0f)) }
        up()
    }

    private val on: TouchInjectionScope.() -> Unit = { turn(40f) }
    private val back: TouchInjectionScope.() -> Unit = { turn(-40f) }

    @Test
    fun `a swipe turns a month, and the next one goes on from it`() {
        show()
        swipe(today, on)
        assertEquals(LocalDate.of(2027, 1, 1), selected)
        compose.onNodeWithText("ינואר 2027").assertExists()
        swipe(LocalDate.of(2027, 1, 13), on)
        assertEquals(LocalDate.of(2027, 2, 1), selected)
        swipe(LocalDate.of(2027, 2, 10), back)
        swipe(LocalDate.of(2027, 1, 13), back)
        assertEquals("the month of today is on today", today, selected)
    }

    @Test
    fun `the month goes with the finger before it is let go`() {
        show()
        val tile = compose.onNodeWithContentDescription("16 בדצמבר", substring = true)
        val before = tile.fetchSemanticsNode().positionInRoot.x
        tile.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(20f, 0f)) }
        }
        compose.waitForIdle()
        val moved = tile.fetchSemanticsNode().positionInRoot.x - before
        assertTrue("moved by $moved", moved > 50f)
        tile.performTouchInput {
            // Put back slowly, not flung to the month before.
            repeat(4) { moveBy(Offset(-10f, 0f), delayMillis = 200) }
            up()
        }
        compose.waitForIdle()
        assertEquals("it was not turned", today, selected)
        assertEquals(before, tile.fetchSemanticsNode().positionInRoot.x)
    }

    @Test
    fun `folded, it is the weeks that turn, over the end of a month too`() {
        show()
        compose.onNodeWithContentDescription("כיווץ לשבוע אחד").performClick()
        compose.waitForIdle()
        swipe(LocalDate.of(2026, 12, 23), on)
        assertEquals(LocalDate.of(2026, 12, 27), selected)
        // This week ends in January, whose days are in it too.
        compose.onNodeWithContentDescription("2 בינואר", substring = true).assertExists()
        swipe(LocalDate.of(2026, 12, 30), on)
        assertEquals(LocalDate.of(2027, 1, 3), selected)
        compose.onNodeWithText("ינואר 2027").assertExists()
        compose.onNodeWithContentDescription("הצגת כל החודש").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("20 בינואר", substring = true).assertExists()
    }

    @Test
    fun `the days under the month turn too, and the month goes with them`() {
        show()
        selected = LocalDate.of(2026, 12, 31)
        compose.onNodeWithText("משהו ביום 31").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(LocalDate.of(2027, 1, 1), selected)
        compose.onNodeWithText("ינואר 2027").assertExists()
        compose.onNodeWithText("משהו ביום 1").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(LocalDate.of(2026, 12, 31), selected)
    }

    @Test
    fun `the zmanim of the selected day open from the bar, and not from the line of the day`() {
        show()
        swipe(today, on)
        compose.onNodeWithText("זמני היום").assertDoesNotExist()
        // The one node of this name, beside today, and not in a page that turns.
        val button = compose.onNodeWithContentDescription("זמני היום")
        val of = button.fetchSemanticsNode().boundsInRoot
        val beside = compose.onNodeWithContentDescription("היום").fetchSemanticsNode().boundsInRoot
        assertEquals(beside.top, of.top)
        button.performClick()
        assertEquals(listOf(LocalDate.of(2027, 1, 1)), zmanim)
    }

    @Test
    fun `the arrows, another calendar and today put the months where they say`() {
        show()
        repeat(3) { compose.onNodeWithContentDescription("החודש הבא").performClick() }
        compose.waitForIdle()
        assertEquals(LocalDate.of(2027, 3, 1), selected)
        actions.basis(MonthBasis.HEBREW)
        compose.waitForIdle()
        compose.onNodeWithText("אדר א׳ תשפ״ז").assertExists()
        swipe(LocalDate.of(2027, 2, 24), on)
        compose.onNodeWithText("אדר ב׳ תשפ״ז").assertExists()
        actions.today()
        compose.waitForIdle()
        compose.onNodeWithText("טבת תשפ״ז").assertExists()
        assertEquals(today, selected)
    }
}
