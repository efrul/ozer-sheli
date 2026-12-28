package io.github.efrul.ozersheli.tts

import android.content.Context
import android.provider.Settings
import androidx.core.content.edit

/**
 * How fast the assistant speaks ("תדבר יותר לאט"), as a part of the speed that the phone's own settings give to every
 * voice. Kept in the app's own preferences and not in the settings store: the voice needs it at once, in between texts.
 */
class VoiceSpeed(private val context: Context) {
    private val prefs = context.getSharedPreferences("voice", Context.MODE_PRIVATE)

    /** 1 is the phone's own speed; from [SLOWEST] to [FASTEST]. */
    var factor: Float
        get() = prefs.getFloat(KEY, NORMAL).coerceIn(SLOWEST, FASTEST)
        set(value) = prefs.edit { putFloat(KEY, value.coerceIn(SLOWEST, FASTEST)) }

    /** For `TextToSpeech.setSpeechRate`, which replaces the phone's own speed and does not add to it. */
    @Suppress("DEPRECATION")
    fun rate(): Float =
        factor * Settings.Secure.getInt(context.contentResolver, Settings.Secure.TTS_DEFAULT_RATE, 100) / 100f

    companion object {
        const val NORMAL = 1f
        const val STEP = 0.2f
        const val SLOWEST = 0.4f
        const val FASTEST = 2f
        private const val KEY = "speed"
    }
}
