@file:OptIn(ExperimentalLayoutApi::class)

package io.github.efrul.ozersheli.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Writing on a screen (docs/design/screens.md §4). It lasts while a field has the focus. One "back" ends it, keeps what
 * was written and stays on the screen; only the next one leaves.
 */
@Stable
internal class Typing(private val focus: FocusManager, private val onEnd: () -> Unit) {
    var on by mutableStateOf(false)
        private set

    /** The keyboard closes, and what was written is kept. */
    fun end() = focus.clearFocus()

    fun focused(has: Boolean) {
        val ended = on && !has
        on = has
        if (ended) onEnd()
    }
}

/** The [Typing] of a screen; [onEnd] keeps what was written. The fields are inside a [typingArea]. */
@Composable
internal fun rememberTyping(onEnd: () -> Unit = {}): Typing {
    val focus = LocalFocusManager.current
    val ended by rememberUpdatedState(onEnd)
    val typing = remember(focus) { Typing(focus) { ended() } }
    // Some keyboards take the first "back" and only close, and all of them have a button that closes: either way the
    // writing is over, or the next "back" would seem to do nothing. Others leave the "back" to the screen.
    val keyboard = WindowInsets.isImeVisible
    LaunchedEffect(keyboard) { if (!keyboard && typing.on) typing.end() }
    BackHandler(enabled = typing.on, onBack = typing::end)
    return typing
}

/** Where the fields of [typing] are. */
internal fun Modifier.typingArea(typing: Typing): Modifier = onFocusChanged { typing.focused(it.hasFocus) }

/** The fields of a form that is saved by a button: with the keyboard up, one "back" does not lose what was filled in. */
@Composable
internal fun Modifier.typingArea(): Modifier = typingArea(rememberTyping())
