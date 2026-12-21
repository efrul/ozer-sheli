package io.github.efrul.ozersheli.ui.navigation

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A shortcut, a widget or a notification opens its screen at once, not the dashboard and then the screen, and "back"
 * leads to the dashboard (the use review, U4).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class OzerNavHostTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val assistant = graph.newAssistantController(app, scope, withSpeech = false)
    private var deepLink by mutableStateOf<Any?>(null)
    private lateinit var back: OnBackPressedDispatcher

    private val dashboard get() = compose.onNodeWithText("מה לעשות?")
    private val notes get() = compose.onNodeWithText("חיפוש בפתקים")

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private fun start(route: Any?) {
        deepLink = route
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                OzerNavHost(graph, assistant, deepLink, onDeepLinkHandled = { deepLink = null })
            }
        }
    }

    @Test
    fun theAppStartsOnTheScreenThatWasAskedFor() {
        // The clock stands still, so this is the first frame.
        compose.mainClock.autoAdvance = false
        start(NotesRoute)
        notes.assertIsDisplayed()
        dashboard.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(100)
        dashboard.assertDoesNotExist()
        compose.runOnIdle { assertNull("the link was handled", deepLink) }
    }

    @Test
    fun backFromItLeadsToTheDashboard() {
        start(NotesRoute)
        compose.runOnIdle { back.onBackPressed() }
        dashboard.assertIsDisplayed()
        notes.assertDoesNotExist()
    }

    @Test
    fun aLinkToTheDashboardDoesNotOpenItTwice() {
        start(HomeRoute)
        dashboard.assertIsDisplayed()
        compose.runOnIdle { assertFalse("back leaves the app", back.hasEnabledCallbacks()) }
    }

    @Test
    fun aScreenAskedForWhileTheAppIsOpenIsThereAtOnce() {
        start(null)
        dashboard.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        // Twice, as a shortcut that is tapped again after going back.
        repeat(2) {
            compose.runOnIdle { deepLink = NotesRoute }
            // The link reaches the host, the host navigates, and the screen is drawn over the dashboard.
            advanceFrames(4)
            notes.assertIsDisplayed()
            // The dashboard leaves some frames later. In the 700ms of a transition it would still be there.
            advanceFrames(16)
            dashboard.assertDoesNotExist()

            compose.runOnIdle { back.onBackPressed() }
            compose.mainClock.advanceTimeBy(2_000)
            dashboard.assertIsDisplayed()
        }
    }

    private fun advanceFrames(count: Int) = repeat(count) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
    }
}
