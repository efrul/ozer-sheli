package io.github.efrul.ozersheli.ui.navigation

import android.app.Application
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.screenshots.Shots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The dashboard is composed once and stays as it was while other screens cover it, unless something in it would go on
 * there. In the transitions it looks as one of the screens of NavHost.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class KeptDashboardTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController
    private var look by mutableStateOf("light")
    private var stays = true
    private var keyboard by mutableIntStateOf(0)
    private var composed = 0
    private var recomposed = 0
    private var measured = 0
    private var taps = 0
    private var lifecycle: Lifecycle? = null
    private var ripple: RippleConfiguration? = null

    private val button get() = compose.onNodeWithText("dashboard, tapped", substring = true)
    private val notes get() = compose.onNodeWithTag("notes")

    @Composable
    private fun Ripple() {
        ripple = LocalRippleConfiguration.current
    }

    @Composable
    private fun Dashboard() {
        remember { composed++ }
        SideEffect { recomposed++ }
        lifecycle = LocalLifecycleOwner.current.lifecycle
        var tapped by rememberSaveable { mutableIntStateOf(0) }
        Column(
            Modifier.background(Color.Blue).fillMaxSize().layout { measurable, constraints ->
                measured++
                val placeable = measurable.measure(
                    constraints.copy(
                        minHeight = 0,
                        maxHeight =
                        constraints.maxHeight - keyboard,
                    ),
                )
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
        ) {
            Button(onClick = { taps = ++tapped }) { Text("dashboard, tapped $tapped") }
            BasicTextField(rememberTextFieldState(), Modifier.testTag("field").fillMaxWidth())
            Ripple()
        }
    }

    @Composable
    private fun Host(nav: NavHostController, kept: Boolean) {
        val fade = remember { DashboardFade() }
        Box(propagateMinConstraints = true) {
            if (kept) KeptDashboard(nav, fade, look, stays = { stays }) { Dashboard() }
            NavHost(nav, HomeRoute, enterTransition = {
                fadeIn(tween(220))
            }, exitTransition = { fadeOut(tween(140)) }) {
                composable<HomeRoute> {
                    if (kept) DashboardPlace(fade) { visible -> tween(if (visible) 220 else 140) } else Dashboard()
                }
                composable<NotesRoute> { Box(Modifier.background(Color.Red).fillMaxSize().testTag("notes")) }
                composable<ListsRoute> { Box(Modifier.background(Color.Green).fillMaxSize()) }
            }
        }
    }

    private fun start() = compose.setContent {
        nav = rememberNavController()
        Host(nav, kept = true)
    }

    private fun open(route: Any = NotesRoute) = compose.runOnIdle { nav.navigate(route) }

    private fun back() = compose.runOnIdle { nav.popBackStack() }

    @Test
    fun `it is composed once, however many times it is covered`() {
        start()
        button.performClick()
        button.assertIsDisplayed()
        repeat(2) {
            open()
            notes.assertIsDisplayed()
            button.assertDoesNotExist()
            compose.runOnIdle {
                assertEquals("what it collects stops", Lifecycle.State.CREATED, lifecycle?.currentState)
            }
            back()
            button.assertIsDisplayed()
            notes.assertDoesNotExist()
            compose.runOnIdle { assertEquals(Lifecycle.State.RESUMED, lifecycle?.currentState) }
        }
        assertEquals(1, composed)
        compose.onNodeWithText("dashboard, tapped 1").assertIsDisplayed()
    }

    @Test
    fun `while it is covered it is not measured and not touched`() {
        start()
        val place = button.fetchSemanticsNode().boundsInRoot.center
        open()
        notes.assertIsDisplayed()
        val before = measured
        repeat(5) {
            keyboard += 10
            compose.waitForIdle()
        }
        assertEquals("the keyboard of the other screen moved", before, measured)
        compose.onRoot().performTouchInput { click(place) }
        compose.runOnIdle { assertEquals("a tap where its button was", 0, taps) }
        back()
        button.assertIsDisplayed()
        assertTrue("it has the room that is left now", measured > before)
    }

    @Test
    fun `the ripple of the touch that opened the screen does not go on behind it`() {
        start()
        compose.runOnIdle { assertNotNull("shown", ripple) }
        val before = recomposed
        open()
        notes.assertIsDisplayed()
        compose.runOnIdle { assertNull("covered", ripple) }
        back()
        button.assertIsDisplayed()
        compose.runOnIdle { assertNotNull("shown again", ripple) }
        assertEquals("the rest of it is not composed for that", before, recomposed)
    }

    @Test
    fun `it is composed again when it was not to stay, and has its state`() {
        start()
        button.performClick()
        stays = false
        open()
        notes.assertIsDisplayed()
        stays = true
        back()
        compose.onNodeWithText("dashboard, tapped 1").assertIsDisplayed()
        assertEquals(2, composed)
    }

    @Test
    fun `it does not stay behind with the focus`() {
        start()
        compose.onNodeWithTag("field").requestFocus()
        open()
        back()
        button.assertIsDisplayed()
        assertEquals(2, composed)
    }

    @Test
    fun `a new look does not compose it behind the screen where the look is chosen`() {
        start()
        open()
        notes.assertIsDisplayed()
        look = "dark"
        compose.waitForIdle()
        assertEquals(1, composed)
        back()
        button.assertIsDisplayed()
        assertEquals(2, composed)
        // On the dashboard itself the look changes in place.
        look = "light"
        open(ListsRoute())
        back()
        assertEquals(2, composed)
    }

    @Test
    fun `under a screen that the app started on it is not composed`() {
        compose.setContent {
            nav = rememberNavController()
            Host(nav, kept = true)
            // At once, before the dashboard could be composed.
            val started = remember { nav.also { it.navigate(NotesRoute) } }
            check(started === nav)
        }
        notes.assertIsDisplayed()
        assertEquals(0, composed)
        back()
        button.assertIsDisplayed()
        assertEquals(1, composed)
    }

    @Test
    fun `in a transition it looks as a screen of NavHost`() {
        lateinit var other: NavHostController
        compose.setContent {
            nav = rememberNavController()
            other = rememberNavController()
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).testTag("kept"), propagateMinConstraints = true) { Host(nav, kept = true) }
                Box(Modifier.weight(1f).testTag("screen"), propagateMinConstraints = true) { Host(other, kept = false) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val seen = mutableSetOf<Int>()
        fun compare(what: String) = repeat(18) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val kept = compose.onNodeWithTag("kept").captureToImage().asAndroidBitmap()
            val screen = compose.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
            assertTrue("$what, frame $frame", kept.sameAs(screen))
            seen += kept.getPixel(kept.width / 2, kept.height / 2)
        }
        compose.runOnUiThread { listOf(nav, other).forEach { it.navigate(NotesRoute) } }
        compare("on the way out")
        compose.runOnUiThread { listOf(nav, other).forEach { it.popBackStack() } }
        compare("on the way back")
        // Turned back in the middle.
        compose.runOnUiThread { listOf(nav, other).forEach { it.navigate(NotesRoute) } }
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        compose.runOnUiThread { listOf(nav, other).forEach { it.popBackStack() } }
        compare("on the way back from the middle")
        assertTrue("the frames show the transition: ${seen.size} colors", seen.size > 10)
    }
}
