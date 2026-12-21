package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.DayTime
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.ui.zmanim.ZmanimActions
import io.github.efrul.ozersheli.ui.zmanim.ZmanimDay
import io.github.efrul.ozersheli.ui.zmanim.ZmanimScreen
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
 * reminder 20 minutes before sunset, the bell's menu, tomorrow (no card), and the methods.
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
        hebrewDate = HebrewDates().format(date, withYear = true),
        times = DayZmanim.day(date),
        candles = LocalDateTime.of(2026, 12, 18, 15, 57),
        reminders = reminders,
    )

    @Test
    fun today() = compose.capture("zmanim") { Screen(day()) }

    @Test
    fun passed() {
        compose.setThemed { Screen(day(reminders = mapOf("sunset" to 20))) }
        compose.onNodeWithText("4 זמנים שכבר עברו").performClick()
        compose.captureScreen("zmanim_passed")
    }

    @Test
    fun bell() {
        compose.setThemed { Screen(day()) }
        compose.onNodeWithContentDescription("תזכורת לחצות היום").performClick()
        compose.captureScreen("zmanim_bell")
    }

    @Test
    fun tomorrow() = compose.capture("zmanim_tomorrow") { Screen(day(today.plusDays(1))) }

    @Test
    fun methods() {
        compose.setThemed { Screen(day()) }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("שיטות"))
        compose.onNodeWithText("שיטות").performClick()
        compose.captureScreen("zmanim_methods")
    }

    @Composable
    private fun Screen(day: ZmanimDay) = ZmanimScreen(day = day, now = now, actions = NoActions, onBack = {})

    private object NoActions : ZmanimActions {
        override fun day(days: Long) = Unit

        override fun place() = Unit

        override fun remind(time: DayTime, minutesBefore: Int?) = Unit
    }
}
