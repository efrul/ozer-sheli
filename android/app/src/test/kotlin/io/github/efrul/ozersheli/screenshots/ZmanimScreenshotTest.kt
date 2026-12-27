package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.ui.zmanim.ZmanRow
import io.github.efrul.ozersheli.ui.zmanim.ZmanimActions
import io.github.efrul.ozersheli.ui.zmanim.ZmanimDay
import io.github.efrul.ozersheli.ui.zmanim.ZmanimScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The zmanim screen (docs/design/screens.md §15, sketch `zmanim`) on the mini phone, in Jerusalem on Wednesday
 * 16.12.2026 at 9:41, as in the sketch: the next zman on its card and what has passed folded, the passed opened, a
 * reminder 20 minutes before sunset, setting one with a tap on a time, tomorrow (no card), and swiping between days.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class ZmanimScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 16)
    private val now = today.atTime(9, 41)

    private fun day(date: LocalDate, reminders: Map<String, Int>) = ZmanimDay(
        place = "ירושלים",
        date = date,
        today = today,
        hebrewDate = HebrewDates().format(date, withYear = false),
        rows = ZmanRow.of(DayZmanim.day(date)),
        candles = LocalDateTime.of(2026, 12, 18, 15, 57),
        reminders = if (date == today) reminders else emptyMap(),
    )

    @Test
    fun today() = compose.capture("zmanim") { Screen() }

    @Test
    fun passed() {
        compose.setThemed { Screen(mapOf("sunset" to 20)) }
        compose.onNodeWithText("זמנים שכבר עברו", substring = true).performClick()
        compose.captureScreen("zmanim_passed")
    }

    /** A tap on a time still ahead offers a reminder before it, and one set shows on its row. */
    @Test
    fun remind() {
        val set = mutableListOf<Pair<String, Int?>>()
        val actions = object : NoActions() {
            override fun remind(date: LocalDate, row: ZmanRow, minutesBefore: Int?) {
                set += row.id to minutesBefore
            }
        }
        compose.setThemed { Screen(actions = actions) }
        compose.onNodeWithText("שקיעה").performScrollTo().performClick()
        compose.captureScreen("zmanim_remind")
        compose.onNodeWithText("20 דקות לפני").performClick()
        compose.waitForIdle()
        assertEquals(listOf("sunset"), set.map { it.first }.distinct())
        assertEquals(20, set.last().second)
    }

    /** Any other time before a zman, or after it, as long as it has not passed. */
    @Test
    fun remindAtAnotherTime() {
        val set = mutableListOf<Int?>()
        val actions = object : NoActions() {
            override fun remind(date: LocalDate, row: ZmanRow, minutesBefore: Int?) {
                set += minutesBefore
            }
        }
        compose.setThemed { Screen(mapOf("sunset" to 50), actions) }
        // The time that was chosen is on the row, and among the ready ones.
        compose.onNodeWithText("תזכורת 50 דקות לפני", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("50 דקות לפני").assertIsDisplayed()
        compose.onNodeWithText("זמן אחר…").performClick()
        compose.onNodeWithText("היום ב-15:51").assertIsDisplayed()
        compose.captureScreen("zmanim_remind_other")

        compose.onNodeWithText("50").performTextReplacement("8")
        compose.onNodeWithText("שעות").performClick()
        compose.onNodeWithText("הזמן הזה כבר עבר.").assertIsDisplayed()
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithText("אחרי").performClick()
        compose.onNodeWithText("מחר ב-00:41").assertIsDisplayed()
        compose.onNodeWithText("אישור").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Int?>(-8 * 60), set)
    }

    @Test
    fun tomorrow() = compose.capture("zmanim_tomorrow") { Screen(start = today.plusDays(1)) }

    /**
     * A swipe goes to the day after or before, to the side its arrow is on. The button on top comes back to today from
     * any of them.
     */
    @Test
    fun aSwipeGoesToTheDaysAround() {
        compose.setThemed { Screen() }
        compose.onNodeWithContentDescription("היום").assertIsNotEnabled()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onNodeWithText("מחר, ", substring = true).assertIsDisplayed()
        compose.onNodeWithText("היום, ", substring = true).assertIsNotDisplayed()
        inWindow(hasContentDescription("היום הבא")).performClick()
        compose.onNodeWithText("יום שישי, ח׳ בטבת").assertIsDisplayed()

        compose.onNodeWithContentDescription("היום").performClick()
        compose.onNodeWithText("היום, ", substring = true).assertIsDisplayed()
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.onNodeWithText("אתמול, ", substring = true).assertIsDisplayed()
    }

    /** A reminder is set on the day that was swiped to. */
    @Test
    fun remindOnAnotherDay() {
        val set = mutableListOf<LocalDate>()
        val actions = object : NoActions() {
            override fun remind(date: LocalDate, row: ZmanRow, minutesBefore: Int?) {
                set += date
            }
        }
        compose.setThemed { Screen(actions = actions) }
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onRoot().performTouchInput { swipeUp() }
        inWindow(hasText("שקיעה") and hasClickAction()).performClick()
        compose.onNodeWithText("20 דקות לפני").performClick()
        compose.waitForIdle()
        assertEquals(listOf(today.plusDays(1)), set)
    }

    /** The days are scrolled as one: the times of the next day come where those of this one were. */
    @Test
    fun theNextDayComesAtTheSameHeight() {
        // The row, and not the card, which names it too.
        val sunset = hasText("שקיעה") and hasClickAction()
        compose.setThemed { Screen(start = today.plusDays(1)) }
        compose.onRoot().performTouchInput { swipeUp(durationMillis = 1_000) }
        val before = inWindow(sunset).getUnclippedBoundsInRoot().top
        compose.onRoot().performTouchInput { swipeRight() }
        // Within a row, as one of the days has its candle lighting.
        assertEquals(before.value, inWindow(sunset).getUnclippedBoundsInRoot().top.value, 60f)
    }

    /** What is on the day that is shown: the day beside it may be there too. */
    private fun inWindow(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).filterToOne(isInWindow)

    /** A screen that stays open past midnight on today goes on with it, and one on another day stays there. */
    @Test
    fun todayGoesOnAtMidnight() {
        var time by mutableStateOf(now)
        compose.setThemed { Screen(now = time) }
        time = today.plusDays(1).atTime(0, 1)
        compose.onNodeWithText("היום, ${HebrewDates().format(today.plusDays(1), withYear = false)}").assertIsDisplayed()
        compose.onNodeWithContentDescription("היום הקודם").performClick()
        time = today.plusDays(2).atTime(0, 1)
        compose.onNodeWithText("יום רביעי, ${HebrewDates().format(today, withYear = false)}").assertIsDisplayed()
    }

    /** The date on top opens the choice of any other day, by its Hebrew date first. */
    @Test
    fun theDateOpensTheChoiceOfAnother() {
        compose.setThemed { Screen() }
        compose.onNodeWithText("היום, ו׳ בטבת").performClick()
        compose.onNodeWithContentDescription("30 בדצמבר", substring = true).performClick()
        compose.onNodeWithText("אישור").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("יום רביעי, כ׳ בטבת").assertIsDisplayed()
        // The card has both dates of a day that is not today.
        compose.onNodeWithText("כ׳ בטבת · 30 בדצמבר").assertIsDisplayed()
    }

    /**
     * The name is on the right and the hour on the left. How long until the next time is under its name, on the card and
     * on the row, so that a long name has the row.
     */
    @Test
    fun aLongNameHasTheRowToItself() {
        compose.setThemed(fontScale = 1.3f) { Screen(now = today.atTime(7, 17)) }
        val left = compose.onAllNodesWithText("בעוד שעה ו-", substring = true, useUnmergedTree = true)
        left.assertCountEquals(2)
        val name = compose.onNodeWithText("סוף זמן קריאת שמע  מג״א", useUnmergedTree = true)
        val under = left[1].getUnclippedBoundsInRoot().top
        assertTrue("$under", under >= name.getUnclippedBoundsInRoot().bottom)
        assertTrue(name.getUnclippedBoundsInRoot().height < 40.dp)
        val hour = compose.onAllNodesWithText("08:24", useUnmergedTree = true)[1].getUnclippedBoundsInRoot()
        assertTrue("$hour", hour.right <= name.getUnclippedBoundsInRoot().left)
    }

    @Composable
    private fun Screen(
        reminders: Map<String, Int> = emptyMap(),
        actions: ZmanimActions = NoActions(),
        start: LocalDate = today,
        now: LocalDateTime = this.now,
    ) = ZmanimScreen(
        start = start,
        now = now,
        day = { day(it, reminders).copy(today = now.toLocalDate()) },
        actions = actions,
        onBack = {},
    )

    private open class NoActions : ZmanimActions {
        override fun place() = Unit

        override fun minyanim() = Unit

        override fun remind(date: LocalDate, row: ZmanRow, minutesBefore: Int?) = Unit
    }
}
