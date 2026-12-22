package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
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
 * reminder 20 minutes before sunset, setting one with a tap on a time, and tomorrow (no card).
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

    private fun day(date: LocalDate = today, reminders: Map<String, Int> = emptyMap()) = ZmanimDay(
        place = "ירושלים",
        date = date,
        today = today,
        hebrewDate = HebrewDates().format(date, withYear = false),
        rows = ZmanRow.of(DayZmanim.day(date)),
        candles = LocalDateTime.of(2026, 12, 18, 15, 57),
        reminders = reminders,
    )

    @Test
    fun today() = compose.capture("zmanim") { Screen(day()) }

    @Test
    fun passed() {
        compose.setThemed { Screen(day(reminders = mapOf("sunset" to 20))) }
        compose.onNodeWithText("זמנים שכבר עברו", substring = true).performClick()
        compose.captureScreen("zmanim_passed")
    }

    /** A tap on a time still ahead offers a reminder before it, and one set shows on its row. */
    @Test
    fun remind() {
        val set = mutableListOf<Pair<String, Int?>>()
        val actions = object : NoActions() {
            override fun remind(row: ZmanRow, minutesBefore: Int?) {
                set += row.id to minutesBefore
            }
        }
        compose.setThemed { Screen(day(), actions) }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("שקיעה"))
        compose.onNodeWithText("שקיעה").performClick()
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
            override fun remind(row: ZmanRow, minutesBefore: Int?) {
                set += minutesBefore
            }
        }
        compose.setThemed { Screen(day(reminders = mapOf("sunset" to 50)), actions) }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("שקיעה"))
        // The time that was chosen is on the row, and among the ready ones.
        compose.onNodeWithText("תזכורת 50 דקות לפני", substring = true).performClick()
        compose.onNodeWithText("50 דקות לפני").assertIsDisplayed()
        compose.onNodeWithText("זמן אחר…").performClick()
        compose.onNodeWithText("היום ב-15:47").assertIsDisplayed()
        compose.captureScreen("zmanim_remind_other")

        compose.onNodeWithText("50").performTextReplacement("8")
        compose.onNodeWithText("שעות").performClick()
        compose.onNodeWithText("הזמן הזה כבר עבר.").assertIsDisplayed()
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithText("אחרי").performClick()
        compose.onNodeWithText("מחר ב-00:37").assertIsDisplayed()
        compose.onNodeWithText("אישור").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Int?>(-8 * 60), set)
    }

    @Test
    fun tomorrow() = compose.capture("zmanim_tomorrow") { Screen(day(today.plusDays(1))) }

    /**
     * The name is on the right and the hour on the left. How long until the next time is under its name, on the card and
     * on the row, so that a long name has the row.
     */
    @Test
    fun aLongNameHasTheRowToItself() {
        compose.setThemed(fontScale = 1.3f) { Screen(day(), now = today.atTime(7, 17)) }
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
    private fun Screen(day: ZmanimDay, actions: ZmanimActions = NoActions(), now: LocalDateTime = this.now) =
        ZmanimScreen(day = day, now = now, actions = actions, onBack = {})

    private open class NoActions : ZmanimActions {
        override fun day(days: Long) = Unit

        override fun today() = Unit

        override fun place() = Unit

        override fun remind(row: ZmanRow, minutesBefore: Int?) = Unit
    }
}
