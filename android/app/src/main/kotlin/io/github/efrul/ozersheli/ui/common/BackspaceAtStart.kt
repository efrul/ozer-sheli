package io.github.efrul.ozersheli.ui.common

import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/**
 * Fields in which "delete" with nothing before the cursor means something: in a checklist it goes back to the row
 * before. A field does not say so by itself, since nothing in its text changes. [onBackspace] says whether it did
 * something; the keyboard tells of it either as a key or as a deletion of the text before the cursor.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun BackspaceAtStart(
    atStart: () -> Boolean,
    onBackspace: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val start by rememberUpdatedState(atStart)
    val backspace by rememberUpdatedState(onBackspace)
    val interceptor = remember {
        PlatformTextInputInterceptor { request, next ->
            next.startInputMethod(
                PlatformTextInputMethodRequest { info ->
                    Backspaces(request.createInputConnection(info)) { start() && backspace() }
                },
            )
        }
    }
    InterceptPlatformTextInput(interceptor) {
        Box(
            modifier.onPreviewKeyEvent { event ->
                val key = event.nativeKeyEvent
                key.keyCode == KeyEvent.KEYCODE_DEL && key.action == KeyEvent.ACTION_DOWN && start() && backspace()
            },
        ) { content() }
    }
}

private class Backspaces(input: InputConnection, private val onBackspace: () -> Boolean) :
    InputConnectionWrapper(input, false) {
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
        (beforeLength > 0 && onBackspace()) || super.deleteSurroundingText(beforeLength, afterLength)

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
        (beforeLength > 0 && onBackspace()) || super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
}
