package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.stopwatch.AppTimer
import io.github.efrul.ozersheli.stopwatch.StopwatchState
import io.github.efrul.ozersheli.stopwatch.Timers
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchActions
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchScreen
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchTab
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Stopwatch and timers (docs/design/screens.md §16, sketch `stopwatch`) on the mini phone: the stopwatch running with
 * two laps, paused, the timers (one running, one paused, one that rings), none, and a new timer of another length.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class StopwatchScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val now = 10_000_000L

    /** 02:14, the second lap at 01:02, as in the sketch. */
    private val running = StopwatchState(runningSince = now - 134_000, laps = listOf(72_000L))

    private val timers = listOf(
        AppTimer("a", "פסטה", 10 * Timers.MINUTE, endsAt = now + 452_000, leftMillis = 0, createdAt = 0),
        AppTimer("b", "כביסה שנייה במכונה של הבניין", 45 * Timers.MINUTE, null, 1_200_000, createdAt = 1),
        AppTimer("c", null, 3 * Timers.MINUTE, endsAt = now - 1_000, leftMillis = 0, ringing = true, createdAt = 2),
    )

    @Test
    fun stopwatch() = compose.capture("stopwatch") { Screen(running, emptyList(), StopwatchTab.STOPWATCH) }

    @Test
    fun stopwatchPaused() = compose.capture("stopwatch_paused") {
        Screen(StopwatchState(banked = 3_725_000), timers, StopwatchTab.STOPWATCH)
    }

    @Test
    fun stopwatchOff() = compose.capture("stopwatch_off") {
        Screen(StopwatchState.OFF, emptyList(), StopwatchTab.STOPWATCH)
    }

    @Test
    fun timers() = compose.capture("timers") { Screen(running, timers, StopwatchTab.TIMERS) }

    @Test
    fun timersNone() = compose.capture("timers_none") { Screen(StopwatchState.OFF, emptyList(), StopwatchTab.TIMERS) }

    /** The two are side by side: a swipe goes from one to the other. */
    @Test
    fun aSwipeGoesBetweenTheTabs() {
        compose.setThemed { Screen(StopwatchState.OFF, emptyList(), StopwatchTab.STOPWATCH) }
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onNodeWithText("טיימרים").assertIsSelected()
        compose.onNodeWithText("זמן אחר").assertIsDisplayed()
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.onNodeWithText("סטופר").assertIsSelected()
        compose.onNodeWithText("זמן אחר").assertIsNotDisplayed()
    }

    @Test
    fun newTimer() {
        compose.setThemed { Screen(StopwatchState.OFF, emptyList(), StopwatchTab.TIMERS) }
        compose.onNodeWithText("זמן אחר").performClick()
        compose.captureScreen("timer_new")
    }

    @Composable
    private fun Screen(stopwatch: StopwatchState, timers: List<AppTimer>, tab: StopwatchTab) = StopwatchScreen(
        stopwatch = stopwatch,
        timers = timers,
        now = now,
        tab = tab,
        actions = NoActions,
        onBack = {},
    )

    private object NoActions : StopwatchActions {
        override fun start() = Unit

        override fun pause() = Unit

        override fun lap() = Unit

        override fun reset() = Unit

        override fun startTimer(millis: Long, label: String?) = Unit

        override fun pauseTimer(id: String) = Unit

        override fun resumeTimer(id: String) = Unit

        override fun addMinute(id: String) = Unit

        override fun cancelTimer(id: String) = Unit
    }
}
