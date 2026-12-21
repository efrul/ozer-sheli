package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantEvent
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.assist.createMenuItems
import io.github.efrul.ozersheli.screenshots.ShotDevice
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The "+" menu over the dashboard. When it closed, what stands behind the bar came back at once, over the height that the
 * menu still had: an opaque block flashed on half the screen (the use review, U2).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class CreateMenuTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private var open by mutableStateOf(false)
    private val events = mutableListOf<AssistantEvent>()

    private fun show() = compose.setThemed {
        HomeScreen(
            state = HomeUiState(loading = false),
            assistant = AssistantUiState(createOpen = open),
            level = { 0f },
            actions = HomeActions(),
            onAssistantEvent = { events += it },
            createItems = createMenuItems(LocalContext.current),
        )
    }

    @Test
    fun closingItChangesNothingAtOnce() {
        show()
        val plain = brightness()
        compose.runOnIdle { open = true }
        compose.waitForIdle()
        val dimmed = brightness()
        val range = plain - dimmed
        assertTrue("the dashboard is dimmed: from $plain to $dimmed", range > 0.2f)

        compose.mainClock.autoAdvance = false
        compose.runOnIdle { open = false }
        var last = dimmed
        repeat(30) { frame ->
            compose.waitForIdle()
            compose.mainClock.advanceTimeByFrame()
            val now = brightness()
            assertTrue("frame $frame jumps from $last to $now", abs(now - last) < range / 2)
            last = now
        }
        assertEquals("the dashboard is back", plain, last, 0.01f)
    }

    /** The items stand over the dock, outside its bounds, and are tapped there. */
    @Test
    fun itsItemsAreTapped() {
        show()
        compose.runOnIdle { open = true }
        compose.onNodeWithText("פתק").performClick()
        compose.onNodeWithText("אוטומציה").performClick()
        assertEquals(listOf("פתק", "אוטומציה"), events.map { (it as AssistantEvent.Chip).chip.label })
    }

    /** How bright the dashboard is where the block was, beside the menu's items and above the bar: 0 to 1. */
    private fun brightness(): Float {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val samples = (1..8).flatMap { i ->
            (0..8).map { j -> pixels[pixels.width * i / 20, pixels.height * (12 + j / 2) / 20] }
        }
        return samples.map { (it.red + it.green + it.blue) / 3 }.average().toFloat()
    }
}
