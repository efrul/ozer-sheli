package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The dashboard shows its sections in the order set in "מראה", without the hidden ones (docs/design/screens.md §10). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class HomeSectionsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun sectionsFollowTheChosenOrder() {
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                HomeScreen(
                    state = HomeUiState(loading = false, sections = listOf(HomeSection.NOTES, HomeSection.UPCOMING)),
                    assistant = AssistantUiState(),
                    level = { 0f },
                    suggestions = emptyList(),
                    actions = HomeActions(),
                    onAssistantEvent = {},
                )
            }
        }
        val notes = compose.onNodeWithText("פתקים").fetchSemanticsNode().boundsInRoot.top
        val upcoming = compose.onNodeWithText("הבא בתור").fetchSemanticsNode().boundsInRoot.top
        assertTrue("notes first, then next up", notes < upcoming)
        compose.onNodeWithText("רשימות").assertDoesNotExist()
        compose.onNodeWithText("במכשיר").assertDoesNotExist()
    }
}
