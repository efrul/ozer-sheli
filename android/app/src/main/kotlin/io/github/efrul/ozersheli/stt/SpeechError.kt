package io.github.efrul.ozersheli.stt

import android.speech.SpeechRecognizer
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R

/** Speech errors as the user sees them (docs/platform/speech.md §4). */
enum class SpeechError(@StringRes val message: Int, val offerTyping: Boolean, val offerSettings: Boolean) {
    NO_MATCH(R.string.speech_error_no_match, offerTyping = true, offerSettings = false),
    NETWORK(R.string.speech_error_network, offerTyping = true, offerSettings = true),

    /** The engine, or the connection to it, broke. It says nothing of the internet: an offline engine does it too. */
    DISCONNECTED(R.string.speech_error_disconnected, offerTyping = true, offerSettings = false),
    LANGUAGE(R.string.speech_error_language, offerTyping = true, offerSettings = true),
    PERMISSION(R.string.speech_error_permission, offerTyping = true, offerSettings = false),
    ENGINE_PERMISSION(R.string.speech_error_engine_permission, offerTyping = true, offerSettings = true),
    BUSY(R.string.speech_error_busy, offerTyping = true, offerSettings = false),
    NO_ENGINE(R.string.speech_error_no_engine, offerTyping = true, offerSettings = true),
    OTHER(R.string.speech_error_other, offerTyping = true, offerSettings = false),
    ;

    companion object {
        fun fromCode(code: Int): SpeechError = when (code) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NO_MATCH

            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> NETWORK

            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
            -> DISCONNECTED

            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> LANGUAGE

            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> ENGINE_PERMISSION

            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> BUSY

            else -> OTHER
        }
    }
}
