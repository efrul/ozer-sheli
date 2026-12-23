package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextStyle
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.screenshots.Shots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A form that is saved by a button: one "back" while a field is written in ends the writing, and does not lose it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], application = Application::class)
class TypingTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var back: OnBackPressedDispatcher
    private var text by mutableStateOf("")
    private var left = 0

    @Test
    fun `back leaves a form only after the writing in it has ended`() {
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            // The screen's own "back", as in the editor of an automation.
            BackHandler { left++ }
            Column(Modifier.typingArea()) {
                PlainField(value = text, onValue = { text = it }, hint = "שם", style = TextStyle.Default)
            }
        }
        val field = compose.onNodeWithContentDescription("שם")
        field.performClick()
        field.performTextInput("בוקר טוב")
        field.assertIsFocused()

        compose.runOnIdle { back.onBackPressed() }
        field.assertIsNotFocused()
        assertEquals("בוקר טוב" to 0, text to left)
        compose.runOnIdle { back.onBackPressed() }
        assertEquals("בוקר טוב" to 1, text to left)
    }
}
