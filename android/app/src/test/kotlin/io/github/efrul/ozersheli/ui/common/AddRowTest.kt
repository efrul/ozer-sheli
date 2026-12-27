package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The row that adds an item, while it is dictated into. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w349dp-h597dp-220dpi", application = Application::class)
class AddRowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aLongItemThatIsSaidIsSeenToItsEnd() {
        var heard by mutableStateOf<String?>(null)
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                AddRow(
                    container = MaterialTheme.colorScheme.surfaceContainer,
                    onAdd = {},
                    focus = remember { FocusRequester() },
                    heard = heard,
                    modifier = Modifier.testTag("row"),
                )
            }
        }
        fun height() = compose.onNodeWithTag("row").fetchSemanticsNode().size.height
        val usual = height()
        heard = "חלב"
        assertEquals("a short one", usual, height())
        heard = "שתי חבילות של גבינה צהובה פרוסה דלת שומן, ואם אין אז גבינה לבנה רגילה"
        assertTrue("a long one is cut", height() > usual)
    }
}
