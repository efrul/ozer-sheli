package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.component.SectionCard
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.stopwatch.StopwatchState
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchActions
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchScreen
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Text of 200% on the small phone is not cut (docs/design/README.md §8), also where the height is fixed. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

    @Test
    fun theWordsOfTheButtonsInALineAreWhole() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                    StopwatchScreen(
                        stopwatch = StopwatchState.OFF,
                        timers = emptyList(),
                        now = 0,
                        tab = StopwatchTab.STOPWATCH,
                        actions = NoActions,
                        onBack = {},
                    )
                }
            }
        }
        listOf("הקפה", "התחלה", "איפוס").forEach(::assertWhole)
    }

    @Test
    fun theWordsOfAChoiceInARowAreWhole() {
        val options = listOf("החלפת מצב", "הדלקה", "כיבוי")
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                    ConnectedChoice(
                        options = options,
                        selected = "הדלקה",
                        onSelect = {},
                        label = { it },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
        options.forEach(::assertWhole)
    }

    @Test
    fun theTitleOfASectionIsOnOneLineBesideItsBadge() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                    SectionCard(title = "אוטומציות", badge = "2 פעילות", onAction = {}) {}
                }
            }
        }
        assertWhole("אוטומציות")
    }

    private fun assertWhole(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertEquals("$text is broken", 1, layout.lineCount)
        assertFalse("$text is cut", layout.hasVisualOverflow)
    }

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
