package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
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
    fun aTileDoesItsActionAndEditChangesThem() {
        val ran = mutableListOf<Action>()
        val saved = mutableListOf<List<String>>()
        var chosen by mutableStateOf(quick)
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        layout = homeOf(HomeSection.SUGGESTED, HomeSection.QUICK),
                        quick = chosen,
                        switches = mapOf(
                            Switch.TORCH to SwitchState(on = false),
                            Switch.BLUETOOTH to SwitchState(on = true, opensSettings = true),
                        ),
                    ),
                    assistant = AssistantUiState(),
                    level = { 0f },
                    actions = HomeActions(
                        onQuick = { ran += it },
                        onSetQuick = { ids ->
                            saved += ids
                            chosen = ids.mapNotNull(ActionCatalog::find)
                        },
                    ),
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

        // The second "עריכה": the first is of "מתאים לעכשיו".
        compose.onAllNodesWithText("עריכה")[1].performClick()
        compose.onNodeWithTag(CONTENT_HANDLE_TAG + ActionCatalog.BLUETOOTH).performTouchInput {
            swipe(center, center - Offset(0f, height * 1.4f), durationMillis = 400)
        }
        compose.onNodeWithContentDescription("הסרה של פנס").performClick()
        compose.onNodeWithText("סטופר").performScrollTo().performClick()
        // Each change is saved as it is made.
        assertEquals(
            listOf(
                listOf(ActionCatalog.torch.id, ActionCatalog.BLUETOOTH, ActionCatalog.NOTE),
                listOf(ActionCatalog.BLUETOOTH, ActionCatalog.NOTE),
                listOf(ActionCatalog.BLUETOOTH, ActionCatalog.NOTE, ActionCatalog.STOPWATCH),
            ),
            saved,
        )
        assertEquals(1, ran.size)
    }

    /** Up to eight, and one always stays: the section is hidden by its switch, not by emptying it. */
    @Test
    fun thereIsRoomForEightAndTheLastOneStays() {
        var chosen by mutableStateOf(ActionCatalog.all.take(ActionCatalog.QUICK_MAX))
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                QuickPanel(
                    chosen = chosen,
                    personal = emptyList(),
                    onChange = { ids -> chosen = ids.mapNotNull(ActionCatalog::find) },
                    onNew = {},
                    onEdit = {},
                    onDismiss = {},
                )
            }
        }
        val full = "יש מקום לשמונה. אחרי הסרה של אחת אפשר להוסיף אחרת."
        compose.onNodeWithText(full).assertExists()
        compose.onNodeWithText("פעולה חדשה").assertDoesNotExist()
        chosen.drop(1).forEach {
            compose.onNodeWithContentDescription("הסרה של ${it.label}").performScrollTo().performClick()
        }
        compose.onNodeWithText(full).assertDoesNotExist()
        compose.onNodeWithText("פעולה חדשה").assertExists()
        compose.onNodeWithContentDescription("הסרה של", substring = true).assertDoesNotExist()
        assertEquals(1, chosen.size)
    }
}
