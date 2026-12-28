package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The dashboard shows its sections in the order that was set, without the hidden ones (docs/design/screens.md §1). */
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
                    state = HomeUiState(
                        loading = false,
                        layout = homeOf(HomeSection.NOTES_AND_LISTS, HomeSection.UPCOMING),
                    ),
                    assistant = AssistantUiState(),
                    level = { 0f },
                    actions = HomeActions(),
                    onAssistantEvent = {},
                )
            }
        }
        val notes = compose.onNodeWithText("פתקים ורשימות").fetchSemanticsNode().boundsInRoot.top
        val upcoming = compose.onNodeWithText("הבא בתור").fetchSemanticsNode().boundsInRoot.top
        assertTrue("notes first, then next up", notes < upcoming)
        compose.onNodeWithText("רשימות").assertDoesNotExist()
        compose.onNodeWithText("נתונים").assertDoesNotExist()
    }
}

/** A dashboard of [sections] alone. */
internal fun homeOf(vararg sections: HomeSection): HomeLayout {
    val rest = HomeSection.entries - sections.toSet()
    return HomeLayout(sections.toList() + rest, rest.toSet())
}
