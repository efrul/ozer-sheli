package io.github.efrul.ozersheli.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.component.CommandBar
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Where typing goes on in the command bar: after the text it was given (the use review, U3). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class CommandBarTest {
    @get:Rule
    val compose = createComposeRule()

    private var text by mutableStateOf("")
    private val reported = mutableListOf<String>()
    private val field get() = compose.onNode(hasSetTextAction())

    private fun show(given: String) {
        text = given
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                CommandBar(
                    state = CommandBarState.TYPING,
                    text = text,
                    onTextChange = {
                        reported += it
                        text = it
                    },
                    onSubmit = {},
                    onFieldClick = {},
                    onPlusClick = {},
                    onMicClick = {},
                )
            }
        }
    }

    @Test
    fun typingGoesOnAfterTheGivenText() {
        // "פתק" in the "+" menu opens the bar with "פתק: ".
        show("פתק: ")
        field.performTextInput("לקנות חלב")
        assertEquals("פתק: לקנות חלב", text)
    }

    @Test
    fun textGivenWhileTypingAlsoHasTheCursorAfterIt() {
        show("")
        field.performTextInput("חל")
        field.performTextInput("ב")
        assertEquals("חלב", text)
        // "תזכורת" in the "+" menu, opened while typing.
        compose.runOnIdle { text = "תזכורת " }
        field.performTextInput("מחר")
        assertEquals("תזכורת מחר", text)
    }

    @Test
    fun theCursorStaysWhereItWasMoved() {
        show("פתק: חלב")
        field.performTextInputSelection(TextRange(5))
        assertEquals("moving the cursor does not change the text", emptyList<String>(), reported)
        field.performTextInput("לקנות ")
        assertEquals("פתק: לקנות חלב", text)
    }
}
