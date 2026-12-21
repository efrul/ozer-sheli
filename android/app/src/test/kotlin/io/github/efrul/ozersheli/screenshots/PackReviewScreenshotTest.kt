package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.packs.PackVerifier
import io.github.efrul.ozersheli.ui.settings.PackImportUi
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The import review (docs/design/screens.md §8) of a pack.json picked from a file: over the settings screen, with the
 * warning that it is not signed and what the pack may do.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class PackReviewScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val manifest = """
        {"format":"ozer-pack/1","id":"community.kitchen","version":"1.2.0","engine":">=0.1.0",
         "name":{"he":"מטבח"},"description":{"he":"טיימר לבישול, המרת כמויות במתכון ורשימת קניות."},
         "permissions":["com.android.alarm.permission.SET_ALARM"],
         "tools":[
           {"id":"kitchen.timer","name":{"he":"טיימר לבישול"},
            "run":{"intent":{"action":"android.intent.action.SET_TIMER"}}},
           {"id":"kitchen.convert","name":{"he":"המרת כמויות"},"run":{"builtin":"convert.unit"}},
           {"id":"kitchen.missing","name":{"he":"חסר במטבח"},"run":{"builtin":"lists.add"}}
         ]}
    """.trimIndent().toByteArray()

    @Test
    fun packReview() {
        review()
        // The tools are listed with a plain comma, as the review's other lists are: "،" is the Arabic comma.
        compose.onNodeWithText("טיימר לבישול, המרת כמויות, חסר במטבח").assertExists()
        compose.captureScreen("pack_review")
    }

    /** Dark, in another preset: the caution must read as one whatever the preset's hues. */
    @Test
    fun packReviewDark() {
        review(StylePresets.Calm, dark = true)
        compose.captureScreen("pack_review_dark")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhonePackReview() = packReview()

    private fun review(preset: StylePreset = StylePresets.Expressive, dark: Boolean = false) {
        val candidate = PackReader(PackVerifier(null)).read(manifest)
        compose.setThemed(preset, dark) {
            SettingsScreen(
                state = SettingsUiState(isDefaultAssistant = true, micGranted = true, version = "0.1.0"),
                actions = SettingsActions(),
                onBack = {},
                packImport = PackImportUi.Review(candidate, replaces = null),
            )
        }
    }
}
