package io.github.efrul.ozersheli.assist

import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.widgets.WidgetIntents

/**
 * The digital-assistant service (docs/platform/assistant.md §2). Android binds it while the app is the default
 * assistant; the window itself is [AssistantSession].
 */
class AssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        active = this
        roleMoved()
    }

    override fun onShutdown() {
        if (active === this) active = null
        roleMoved()
        super.onShutdown()
    }

    /** The app became the default assistant or stopped being it: the listening service may no longer be needed. */
    private fun roleMoved() {
        (application as? OzerApp)?.let { it.graph.backgroundListening.refresh() }
    }

    /** "Hey…" on the lock screen or the assist gesture while locked: open listening. */
    override fun onLaunchVoiceAssistFromKeyguard() {
        showSession(modeArgs(WidgetIntents.MODE_LISTEN), VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE)
    }

    companion object {
        const val EXTRA_MODE = WidgetIntents.EXTRA_MODE

        /** [look]: the session's only work is to get the screen. */
        const val MODE_LOOK = "look"

        @Volatile
        private var active: AssistantService? = null

        /** Opens the assistant window when this app is the active assistant; false otherwise. */
        fun show(mode: String?): Boolean {
            val service = active ?: return false
            service.showSession(modeArgs(mode), 0)
            return true
        }

        fun running(): Boolean = active != null

        /**
         * Asks Android for the screen on top, for [io.github.efrul.ozersheli.platform.ScreenLook]: a session that shows
         * nothing gets it into the app's `ScreenContent`, and closes. False when the app is not the active assistant.
         */
        fun look(): Boolean {
            val service = active ?: return false
            val what = VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT
            service.showSession(modeArgs(MODE_LOOK), what)
            return true
        }

        private fun modeArgs(mode: String?) = Bundle().apply { if (mode != null) putString(EXTRA_MODE, mode) }
    }
}
