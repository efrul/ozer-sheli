package io.github.efrul.ozersheli.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Whether the phone can read an answer aloud: what is missing when it cannot (docs/platform/speech.md §8). */
enum class HebrewVoice {
    READY,

    /** There is an engine, without Hebrew, or with a Hebrew voice that was not downloaded. */
    NO_HEBREW,

    /** No text-to-speech engine at all. */
    NO_ENGINE,
    ;

    companion object {
        /** Asks the phone's engine, which has to start for it. One that does not start in time counts as none. */
        suspend fun check(context: Context): HebrewVoice = withContext(Dispatchers.Main.immediate) {
            var engine: TextToSpeech? = null
            try {
                val status = withTimeoutOrNull(STARTS_WITHIN_MS) {
                    suspendCancellableCoroutine { waiting ->
                        engine = TextToSpeech(context.applicationContext) { if (waiting.isActive) waiting.resume(it) }
                    }
                }
                when {
                    status != TextToSpeech.SUCCESS -> NO_ENGINE
                    engine?.speaksHebrew() == true -> READY
                    else -> NO_HEBREW
                }
            } finally {
                engine?.shutdown()
            }
        }

        private const val STARTS_WITHIN_MS = 10_000L
    }
}

internal val HEBREW: Locale = Locale.forLanguageTag("he-IL")

/** Sets the engine to Hebrew; false when it has no Hebrew voice. */
internal fun TextToSpeech.speaksHebrew(): Boolean =
    setLanguage(HEBREW).let { it != TextToSpeech.LANG_MISSING_DATA && it != TextToSpeech.LANG_NOT_SUPPORTED }
