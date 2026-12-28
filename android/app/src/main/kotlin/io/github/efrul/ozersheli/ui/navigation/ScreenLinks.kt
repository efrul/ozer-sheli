package io.github.efrul.ozersheli.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry

/**
 * The screens that are asked for from outside the app: by a shortcut, a widget, a notification or the assistant.
 *
 * While the app is open the screen opens in the call itself, and not when what was drawn last is composed again: Android
 * asks for it before it draws the app that comes back, and then the first thing that is seen is that screen, and not the
 * dashboard that was left there.
 *
 * An editor with changes that were not saved ([rememberLinkWaits]) is asked first, and the screen opens once it was
 * left; when it stays, the link is forgotten ([onForgotten]).
 */
@Stable
class ScreenLinks(private val onForgotten: () -> Unit = {}) {
    private var waiting: Any? = null
    private var opens: ((Any) -> Unit)? = null
    private var leaves: (entry: String, route: Any) -> Boolean = { _, _ -> true }

    /** The editor that has something to lose: its place in the back stack, and what asks about it there. */
    internal class Editor(val entry: String, val ask: () -> Unit)

    internal var editor: Editor? = null

    /** The link that waits for the editor at [entry] to be left. */
    private class Held(val route: Any, val entry: String)

    private var held: Held? = null

    /** Whether a screen was opened that is not composed yet: what would be drawn now is the one before it. */
    var arriving = false
        private set

    /** Opens the screen of [route] now, or as the app starts, or after the editor that is open was left. */
    fun open(route: Any) {
        forget()
        val opens = opens
        val editor = editor
        when {
            opens == null -> waiting = route

            editor != null && leaves(editor.entry, route) -> {
                held = Held(route, editor.entry)
                editor.ask()
            }

            else -> {
                arriving = true
                opens(route)
            }
        }
    }

    /** The editor stays open: the link that waited for it, if any, is not opened later. */
    internal fun forget() {
        if (held == null) return
        held = null
        onForgotten()
    }

    /** The screen at [entry] is in front now. When it is not the editor that a link waited for, the link goes on. */
    internal fun moved(entry: String) {
        val opens = opens ?: return
        val route = held?.takeIf { it.entry != entry }?.route ?: return
        held = null
        arriving = true
        opens(route)
    }

    /** The screen that was opened is composed. */
    internal fun arrived() {
        arriving = false
    }

    /** The screen that the app starts on, once; null for the dashboard. */
    internal fun start(): Any? = waiting.also { waiting = null }

    /**
     * The app's screens are there, and [opens] opens one more; [leaves] tells whether that would take away the one at a
     * place in the back stack.
     */
    internal fun attach(leaves: (entry: String, route: Any) -> Boolean, opens: (Any) -> Unit) {
        this.leaves = leaves
        this.opens = opens
        start()?.let(opens)
    }

    /** The app's screens are gone. */
    internal fun detach() {
        opens = null
    }
}

/** The app's [ScreenLinks]; null where there are no screens around, as in a test of one screen. */
internal val LocalScreenLinks = staticCompositionLocalOf<ScreenLinks?> { null }

/**
 * While an editor has changes that were not saved ([changed]), a link from outside waits, and [onAsk] asks about them
 * as "back" does. Once the editor is left, saved or not, the link goes on. The result forgets it: for when the editor
 * stays after all, or when what is asked now is "back".
 */
@Composable
internal fun rememberLinkWaits(changed: Boolean, onAsk: () -> Unit): () -> Unit {
    val links = LocalScreenLinks.current
    val entry = (LocalViewModelStoreOwner.current as? NavBackStackEntry)?.id
    val ask by rememberUpdatedState(onAsk)
    DisposableEffect(links, entry, changed) {
        val editor = if (changed && entry != null) ScreenLinks.Editor(entry) { ask() } else null
        if (editor != null) links?.editor = editor
        onDispose { if (editor != null && links?.editor === editor) links?.editor = null }
    }
    return remember<() -> Unit>(links) { { links?.forget() } }
}
