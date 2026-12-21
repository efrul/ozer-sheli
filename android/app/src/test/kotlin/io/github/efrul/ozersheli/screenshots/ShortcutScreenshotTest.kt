package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.surfaces.AssistantShortcutDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "מה הקיצור יפתח?", over the app whose list of shortcuts led to it (docs/platform/assistant.md §6). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class ShortcutScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun assistantShortcut() {
        compose.setThemed {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            AssistantShortcutDialog(onPick = {}, onDismiss = {})
        }
        compose.captureScreen("assistant_shortcut")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAssistantShortcut() = assistantShortcut()
}
