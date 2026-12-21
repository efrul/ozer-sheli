package io.github.efrul.ozersheli.tts

import android.media.AudioAttributes

/**
 * How the assistant sounds to Android. Its answers and its listening signs share a usage, so they go to the same speaker
 * or headphones, at the same volume.
 */
object AssistantAudio {
    val SPEECH: AudioAttributes = of(AudioAttributes.CONTENT_TYPE_SPEECH)
    val SIGN: AudioAttributes = of(AudioAttributes.CONTENT_TYPE_SONIFICATION)

    private fun of(content: Int): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(content)
        .build()
}
