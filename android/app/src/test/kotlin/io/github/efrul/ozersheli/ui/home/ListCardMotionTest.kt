package io.github.efrul.ozersheli.ui.home

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.designsystem.component.WavyProgress
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The list card's wave shows a stored value, so it keeps still with the system's animations on. A wave that travels
 * redraws the dashboard every frame for as long as a list is on it: APK-Runner's run of the app hung there as soon as
 * a typed request created the first list.
 *
 * Compose tests cancel infinite animations while their clock advances on its own, so the clock is advanced by hand
 * here; [runningWork_travels] checks that this way does see a wave that travels.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class ListCardMotionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun listCard_keepsStill() {
        val list = ListSummary(id = 1, name = "קניות", icon = "cart", pinned = false, total = 4, doneCount = 2)

        assertFalse(changesOverTime { ListSummaryCard(list, onClick = {}, modifier = Modifier.width(CARD_WIDTH)) })
    }

    @Test
    fun runningWork_travels() {
        assertTrue(
            changesOverTime { WavyProgress(progress = { 0.5f }, modifier = Modifier.width(CARD_WIDTH), moving = true) },
        )
    }

    /** Whether [content] draws differently a moment later, once its wave has grown in from a flat line. */
    private fun changesOverTime(content: @Composable () -> Unit): Boolean {
        compose.mainClock.autoAdvance = false
        compose.setThemed(content = content)
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        val before = snapshot()
        compose.mainClock.advanceTimeBy(STEP_MS)
        return !before.sameAs(snapshot())
    }

    private fun snapshot(): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

    private companion object {
        val CARD_WIDTH = 184.dp
        const val SETTLE_MS = 2_000L
        const val STEP_MS = 250L
    }
}
