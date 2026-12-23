package io.github.efrul.ozersheli.ui.reminders

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDateTime

/** The editor of a reminder is a window of its own, over the whole screen (screens.md §5). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ReminderEditorDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = LocalDateTime.of(2026, 12, 16, 8, 30)

    /** Whether the clock and the icons of the status bar are dark, as over a light screen. */
    private fun darkIcons(darkTheme: Boolean): Boolean {
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = darkTheme, dynamicColor = false) {
                ReminderEditorDialog(ReminderDraft.new(now).copy(id = 7, text = "להתקשר לדני"), now, {}, {})
            }
        }
        compose.waitForIdle()
        val window = requireNotNull(ShadowDialog.getLatestDialog().window)
        return WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
    }

    @Test
    fun theStatusBarIsSeenOverALightEditor() = assertEquals(true, darkIcons(darkTheme = false))

    @Test
    fun theStatusBarIsSeenOverADarkEditor() = assertEquals(false, darkIcons(darkTheme = true))
}
