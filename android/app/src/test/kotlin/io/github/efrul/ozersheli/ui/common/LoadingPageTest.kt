package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The indicator of a screen that is being read is only for one that takes a while. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LoadingPageTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `an indicator shows only after a while`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) { LoadingPage() }
        }
        val indicator = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
        compose.mainClock.advanceTimeBy(200)
        indicator.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(400)
        indicator.assertExists()
    }
}
