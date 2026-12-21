package io.github.efrul.ozersheli.ui.navigation

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The dashboard says when its card can be seen: after a question the microphone opens by itself only then
 * (docs/platform/speech.md §8, `AssistantControllerTest`).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class DashboardSightTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val assistant = graph.newAssistantController(app, scope, withSpeech = false)
    private var deepLink by mutableStateOf<Any?>(null)
    private lateinit var back: OnBackPressedDispatcher

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    @Test
    fun `the dashboard is in sight until another screen covers it, and again after going back`() {
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                OzerNavHost(graph, assistant, deepLink, onDeepLinkHandled = { deepLink = null })
            }
        }
        compose.runOnIdle { assertTrue(assistant.inSight) }
        compose.runOnIdle { deepLink = NotesRoute }
        compose.runOnIdle { assertFalse("the notes cover it", assistant.inSight) }
        compose.runOnIdle { back.onBackPressed() }
        compose.runOnIdle { assertTrue("back on the dashboard", assistant.inSight) }
    }
}
