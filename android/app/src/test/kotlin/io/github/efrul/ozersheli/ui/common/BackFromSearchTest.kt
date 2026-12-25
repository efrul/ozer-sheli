package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import io.github.efrul.ozersheli.ui.packs.PacksActions
import io.github.efrul.ozersheli.ui.packs.PacksScreen
import io.github.efrul.ozersheli.ui.packs.PacksUiState
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One "back" ends a search and stays, by the phone and by the arrow; only the next one leaves the screen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class BackFromSearchTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var back: OnBackPressedDispatcher
    private var left = 0

    private fun check(search: String, screen: @Composable (onBack: () -> Unit) -> Unit) {
        compose.setThemed {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            screen { left++ }
        }
        for (goBack in listOf({ back.onBackPressed() }, null)) {
            compose.onNodeWithContentDescription(search).performTextInput("אוטובוס")
            compose.onNodeWithText("אוטובוס").assertExists()
            if (goBack == null) {
                compose.onNodeWithContentDescription("חזרה").performClick()
            } else {
                compose.runOnIdle(goBack)
            }
            compose.waitForIdle()
            compose.onNodeWithText("אוטובוס").assertDoesNotExist()
            assertEquals(0, left)
        }
        compose.onNodeWithContentDescription("חזרה").performClick()
        assertEquals(1, left)
    }

    @Test
    fun packs() = check("חיפוש בחבילות") { onBack ->
        PacksScreen(PacksUiState(groups = emptyList()), PacksActions(onBack = onBack))
    }

    @Test
    fun settings() = check("חיפוש בהגדרות") { onBack ->
        SettingsScreen(SettingsUiState(loaded = true), SettingsActions(), onBack = onBack)
    }
}
