package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "גישה מהירה" (U19): the chosen actions in order, each doing its action, and "עריכה" that orders them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class QuickAccessTest {
    @get:Rule
    val compose = createComposeRule()

    private val quick = listOf(ActionCatalog.torch, ActionCatalog.note, ActionCatalog.bluetooth)

    @Test
    fun aTileDoesItsActionAndEditOrdersThem() {
        val ran = mutableListOf<Action>()
        var saved: List<String>? = null
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        sections = listOf(HomeSection.SUGGESTED, HomeSection.QUICK),
                        quick = quick,
                        switches = mapOf(
                            Switch.TORCH to SwitchState(on = false),
                            Switch.BLUETOOTH to SwitchState(on = true, opensSettings = true),
                        ),
                    ),
                    assistant = AssistantUiState(),
                    level = { 0f },
                    actions = HomeActions(onQuick = { ran += it }, onSetQuick = { saved = it }),
                    onAssistantEvent = {},
                )
            }
        }
        // With nothing to suggest, the row is still there, so that quick access does not move.
        compose.onNodeWithText("אין כרגע הצעות").assertExists()
        compose.onNodeWithText("כבוי").assertExists()
        compose.onNodeWithText("פותח הגדרות").assertExists()
        compose.onNodeWithText("פתק").performClick()
        assertEquals(listOf(ActionCatalog.NOTE), ran.map { it.id })

        compose.onNodeWithText("עריכה").performClick()
        compose.onNodeWithContentDescription("להעלות את בלוטות׳").performClick()
        compose.onAllNodesWithText("פנס").onLast().performClick()
        compose.onNodeWithText("סטופר").performClick()
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(listOf(ActionCatalog.BLUETOOTH, ActionCatalog.NOTE, ActionCatalog.STOPWATCH), saved)
        assertTrue(ran.size == 1)
    }
}
