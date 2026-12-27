package io.github.efrul.ozersheli.automations

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import io.github.efrul.ozersheli.builtins.PhoneEvents

/**
 * Tells [emit] that music, a video or a podcast began or stopped (`trigger.music`), from what the phone plays as media
 * ([AudioManager.registerAudioPlaybackCallback], with no permission). A change counts only after it lasts [STAYS_MS],
 * so that neither the gap between two songs nor a short sound of an app is one. What plays when listening starts is no
 * change. Everything here is on the thread of [main].
 */
internal class MusicPlaying(
    private val audio: () -> AudioManager?,
    private val main: Handler,
    private val emit: (Map<String, Any?>) -> Unit,
) : AudioManager.AudioPlaybackCallback() {
    private var registered = false

    /** As was told last. */
    private var told = false

    /** As it is now, for less than [STAYS_MS] when it is not [told]. */
    private var plays = false

    private val tell = Runnable {
        if (!registered || plays == told) return@Runnable
        told = plays
        emit(mapOf("watch" to PhoneEvents.MUSIC, "state" to if (plays) PhoneEvents.STARTED else PhoneEvents.STOPPED))
    }

    fun listen(on: Boolean) {
        if (on == registered) return
        val audio = audio() ?: return
        registered = on
        main.removeCallbacks(tell)
        if (on) {
            told = isMedia(audio.activePlaybackConfigurations)
            plays = told
            audio.registerAudioPlaybackCallback(this, main)
        } else {
            audio.unregisterAudioPlaybackCallback(this)
        }
    }

    override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
        val now = isMedia(configs)
        if (!registered || now == plays) return
        plays = now
        main.removeCallbacks(tell)
        if (now != told) main.postDelayed(tell, STAYS_MS)
    }

    private fun isMedia(configs: List<AudioPlaybackConfiguration>): Boolean =
        configs.any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }

    companion object {
        const val STAYS_MS = 4_000L
    }
}
