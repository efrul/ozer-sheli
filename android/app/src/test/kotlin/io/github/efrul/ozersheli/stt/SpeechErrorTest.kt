package io.github.efrul.ozersheli.stt

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which message each code of Android gets (docs/platform/speech.md §4). */
class SpeechErrorTest {
    @Test
    fun `each code says what went wrong, and only a network error speaks of the internet`() {
        val expected = mapOf(
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT to SpeechError.NETWORK,
            SpeechRecognizer.ERROR_NETWORK to SpeechError.NETWORK,
            SpeechRecognizer.ERROR_AUDIO to SpeechError.OTHER,
            SpeechRecognizer.ERROR_SERVER to SpeechError.DISCONNECTED,
            SpeechRecognizer.ERROR_CLIENT to SpeechError.OTHER,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT to SpeechError.NO_MATCH,
            SpeechRecognizer.ERROR_NO_MATCH to SpeechError.NO_MATCH,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY to SpeechError.BUSY,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS to SpeechError.ENGINE_PERMISSION,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS to SpeechError.DISCONNECTED,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED to SpeechError.DISCONNECTED,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED to SpeechError.LANGUAGE,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE to SpeechError.LANGUAGE,
        )
        assertEquals(expected, expected.mapValues { (code, _) -> SpeechError.fromCode(code) })
    }
}
