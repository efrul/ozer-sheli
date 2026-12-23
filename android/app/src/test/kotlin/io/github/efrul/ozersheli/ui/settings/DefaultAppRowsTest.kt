package io.github.efrul.ozersheli.ui.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "ברירות מחדל" while the apps are still being read (docs/design/screens.md §10). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class DefaultAppRowsTest {
    @get:Rule
    val compose = createComposeRule()

    private var apps by mutableStateOf<List<DefaultAppChoice>?>(null)

    @Test
    fun whatIsUnderTheAppsDoesNotMoveWhenTheyWereRead() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = true, defaultApps = apps),
                actions = SettingsActions(),
                onBack = {},
                initialTopic = SettingsTopic.DEFAULTS,
            )
        }
        val calls = compose.onNodeWithText("חיוג ישיר")
        val before = calls.getUnclippedBoundsInRoot().top
        apps = DefaultAppKind.entries.map {
            DefaultAppChoice(it, "pack/${it.param}", listOf(DefaultAppOption("own", "העוזר")), "own", canAsk = false)
        }
        compose.waitForIdle()
        compose.onNodeWithText("ניווט").assertExists()
        assertEquals(before, calls.getUnclippedBoundsInRoot().top)
    }
}
