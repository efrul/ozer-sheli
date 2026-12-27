package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Text of 200% on the small phone is not cut (docs/design/README.md §8), also where the height is fixed. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w349dp-h597dp-220dpi", application = Application::class)
class LargeFontTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bothLinesOfAStepPillAreInIt() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                    StepPill(
                        title = "דצמבר 2026",
                        subtitle = "כסלו–טבת תשפ״ז",
                        labels = StepLabels("בחירה", "הקודם", "הבא"),
                        onPick = {},
                        onStep = {},
                        modifier = Modifier.fillMaxWidth().testTag("pill"),
                    )
                }
            }
        }
        val pill = compose.onNodeWithTag("pill").fetchSemanticsNode().boundsInRoot
        listOf("דצמבר 2026", "כסלו–טבת תשפ״ז").forEach { text ->
            val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            assertEquals("$text is cut", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
            assertTrue("$text is out of the pill", node.positionInRoot.y >= pill.top)
            assertTrue("$text is out of the pill", node.positionInRoot.y + node.size.height <= pill.bottom + 1)
        }
    }
}
