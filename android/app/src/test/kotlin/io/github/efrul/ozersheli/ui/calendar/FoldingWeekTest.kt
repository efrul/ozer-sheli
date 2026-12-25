package io.github.efrul.ozersheli.ui.calendar

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.screenshots.Shots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The weeks of the month fold as they did with `AnimatedVisibility`, and are not composed again when they open. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class FoldingWeekTest {
    @get:Rule
    val compose = createComposeRule()

    private var folded by mutableStateOf(false)
    private var selected by mutableStateOf(1)
    private var composed = 0

    @Composable
    private fun Month(modifier: Modifier, week: @Composable (open: Boolean, content: @Composable () -> Unit) -> Unit) {
        Column(modifier.fillMaxHeight().background(Color.LightGray)) {
            repeat(5) { index ->
                week(!folded || index == selected) {
                    remember { composed++ }
                    Text("week $index", Modifier.background(Color(0xFF2040A0 + index * 0x300000)).fillMaxSize())
                }
            }
            Text("under the month", Modifier.background(Color.Yellow))
        }
    }

    private fun shot(tag: String): Bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()

    @Test
    fun `every frame is as with AnimatedVisibility`() {
        compose.setContent {
            Row {
                Month(Modifier.weight(1f).testTag("folding")) { open, content ->
                    FoldingWeek(open, 50.dp) { content() }
                }
                Month(Modifier.weight(1f).testTag("animated")) { open, content ->
                    AnimatedVisibility(
                        visible = open,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) { Row(Modifier.height(50.dp)) { content() } }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val different = mutableListOf<String>()
        fun compare(what: String, change: () -> Unit) {
            compose.runOnUiThread { change() }
            repeat(60) { frame ->
                compose.mainClock.advanceTimeByFrame()
                if (!shot("folding").sameAs(shot("animated"))) different += "$what $frame"
            }
        }
        compare("fold") { folded = true }
        compare("another week") { selected = 3 }
        compare("open") { folded = false }
        compose.runOnUiThread { folded = true }
        repeat(6) { compose.mainClock.advanceTimeByFrame() }
        compare("opened in the middle of a fold") { folded = false }
        assertEquals(emptyList<String>(), different)
    }

    @Test
    fun `a week that was seen stays composed, and is not there while it is closed`() {
        folded = true
        compose.setContent { Month(Modifier) { open, content -> FoldingWeek(open, 50.dp) { content() } } }
        compose.onNodeWithText("week 1").assertIsDisplayed()
        assertEquals("only the week that is seen", 1, composed)
        folded = false
        compose.onNodeWithText("week 4").assertIsDisplayed()
        assertEquals(5, composed)
        repeat(2) {
            folded = true
            compose.waitForIdle()
            compose.onNodeWithText("week 4").assertDoesNotExist()
            compose.onNodeWithText("week 1").assertIsDisplayed()
            folded = false
            compose.waitForIdle()
            compose.onNodeWithText("week 4").assertIsDisplayed()
        }
        assertEquals("the same ones", 5, composed)
        assertTrue(folded.not())
    }
}
