package io.github.efrul.ozersheli.ui.navigation

import androidx.compose.runtime.Stable

/**
 * The screens that are asked for from outside the app: by a shortcut, a widget, a notification or the assistant.
 *
 * While the app is open the screen opens in the call itself, and not when what was drawn last is composed again: Android
 * asks for it before it draws the app that comes back, and then the first thing that is seen is that screen, and not the
 * dashboard that was left there.
 */
@Stable
class ScreenLinks {
    private var waiting: Any? = null
    private var opens: ((Any) -> Unit)? = null

    /** Whether a screen was opened that is not composed yet: what would be drawn now is the one before it. */
    var arriving = false
        private set

    /** Opens the screen of [route] now, or as the app starts. */
    fun open(route: Any) {
        val opens = opens
        if (opens == null) {
            waiting = route
        } else {
            arriving = true
            opens(route)
        }
    }

    /** The screen that was opened is composed. */
    internal fun arrived() {
        arriving = false
    }

    /** The screen that the app starts on, once; null for the dashboard. */
    internal fun start(): Any? = waiting.also { waiting = null }

    /** The app's screens are there, and [opens] opens one more; with null they are gone. */
    internal fun attach(opens: ((Any) -> Unit)?) {
        this.opens = opens
        if (opens != null) start()?.let(opens)
    }
}
