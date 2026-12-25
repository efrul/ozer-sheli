package io.github.efrul.ozersheli.ui.common

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Short messages over the screens, one at a time. A message outlives the screen that it is from: a note that was deleted
 * in its editor is brought back from the screen under it (docs/design/screens.md §4).
 */
@Stable
internal class Messages(private val scope: CoroutineScope) {
    val host = SnackbarHostState()
    private var shown: Job? = null

    /**
     * Shows [text] in place of what is shown now, with a button [action] when there is something to do about it. Then it
     * stays longer: "ביטול" is all there is against a mistake, since nothing asked before it.
     */
    fun show(text: String, action: String? = null, onAction: () -> Unit = {}) {
        shown?.cancel()
        shown = scope.launch {
            val duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long
            val result = host.showSnackbar(text, action, duration = duration)
            if (result == SnackbarResult.ActionPerformed) onAction()
        }
    }
}

/** The app's [Messages]; null where there are no screens around, as in a test of one screen. */
internal val LocalMessages = staticCompositionLocalOf<Messages?> { null }
