package io.github.efrul.ozersheli.stt

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/** What a listening session reports, in order: Ready → Speaking → Level/Partial… → Ended → Final, or Error. */
sealed interface SpeechEvent {
    data object Ready : SpeechEvent

    data object Speaking : SpeechEvent

    /** The engine heard the end and stopped listening; the words are on their way. Not every engine says so. */
    data object Ended : SpeechEvent

    /** Input level, 0..1. */
    data class Level(val value: Float) : SpeechEvent

    data class Partial(val text: String) : SpeechEvent

    /** Hypotheses best first, with confidences when the engine gives them. */
    data class Final(val hypotheses: List<String>, val confidences: List<Float>) : SpeechEvent

    /** The words up to a pause of a long dictation, best first; it goes on listening ([LongSpeech]). */
    data class Piece(val hypotheses: List<String>) : SpeechEvent

    data class Error(val error: SpeechError) : SpeechEvent
}

/** The microphone as the assistant uses it. An interface so the controller can be tested without Android. */
interface SpeechPort {
    fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit)

    /** Stop listening and deliver the final result. */
    fun stop()

    /** Stop without a result. */
    fun cancel()

    fun release()
}

/**
 * Listens through the installed speech engine (docs/platform/speech.md): he-IL, partial results, 5 hypotheses,
 * prefer offline, biasing words on Android 13+. "Busy" is retried once after 300 ms, and an unsupported "he-IL" is
 * retried once as "iw-IL". A connection to the engine that broke is never used again, and when it broke before the
 * microphone opened, a new one is tried once (#154). Must be used on the main thread.
 */
class SpeechInput(private val context: Context, private val engines: SpeechEngines) : SpeechPort {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var recognizerEngine: ComponentName? = null
    private var onEvent: (SpeechEvent) -> Unit = {}
    private var biasing: List<String> = emptyList()
    private var language = LANGUAGE
    private var retriedBusy = false
    private var retriedLanguage = false
    private var retriedConnection = false
    private var active = false

    /** The microphone opened, so words may have been said, and a retry would lose them without a word about it. */
    private var opened = false

    /** The next try is on its way. Until then whatever the engine says is of the one that failed. */
    private var waiting = false

    override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
        this.onEvent = onEvent
        this.biasing = biasing
        handler.removeCallbacksAndMessages(null)
        waiting = false
        language = LANGUAGE
        retriedBusy = false
        retriedLanguage = false
        retriedConnection = false
        val engine = engines.choose()
        if (engine == null && !SpeechRecognizer.isRecognitionAvailable(context)) {
            onEvent(SpeechEvent.Error(SpeechError.NO_ENGINE))
            return
        }
        begin(engine)
    }

    private fun begin(engine: ComponentName?) {
        val current = recognizer
        val speech = if (current != null && recognizerEngine == engine) {
            current.cancel()
            current
        } else {
            current?.destroy()
            SpeechRecognizer.createSpeechRecognizer(context, engine).also {
                recognizer = it
                recognizerEngine = engine
            }
        }
        speech.setRecognitionListener(listener)
        active = true
        opened = false
        waiting = false
        speech.startListening(recognizerIntent(language, biasing))
    }

    private fun beginLater() {
        waiting = true
        handler.postDelayed({ if (active) begin(recognizerEngine) }, RETRY_MS)
    }

    /**
     * Lets go of a connection that broke. Android 13 can keep it broken for good: each listening on the same recognizer
     * then fails at once, and only destroying it takes the connection out of the ones the system keeps for the app.
     */
    private fun disconnect() {
        recognizer?.destroy()
        recognizer = null
    }

    override fun stop() {
        if (waiting) {
            // Nothing was heard, and the microphone does not open after it was closed.
            cancel()
            onEvent(SpeechEvent.Error(SpeechError.NO_MATCH))
        } else if (active) {
            recognizer?.stopListening()
        }
    }

    override fun cancel() {
        active = false
        waiting = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
    }

    override fun release() {
        cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = emit(SpeechEvent.Ready)

        override fun onBeginningOfSpeech() = emit(SpeechEvent.Speaking)

        override fun onRmsChanged(rmsdB: Float) = emit(SpeechEvent.Level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = emit(SpeechEvent.Ended)

        override fun onError(error: Int) {
            if (!active || waiting) return
            // The code, and never what was said: the message on screen is the same for a few of them.
            Log.w(TAG, "Speech error $error, the microphone ${if (opened) "was open" else "did not open"}")
            val failure = SpeechError.fromCode(error)
            if (failure == SpeechError.DISCONNECTED) disconnect()
            when {
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && !retriedBusy -> {
                    retriedBusy = true
                    beginLater()
                }

                (error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_SERVER) &&
                    !opened && !retriedConnection -> {
                    retriedConnection = true
                    // Not at once: the system hears of the old connection's end and of the new one apart, in any order.
                    beginLater()
                }

                (
                    error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                    ) && !retriedLanguage -> {
                    retriedLanguage = true
                    language = LEGACY_LANGUAGE
                    begin(recognizerEngine)
                }

                else -> {
                    active = false
                    onEvent(SpeechEvent.Error(failure))
                }
            }
        }

        override fun onResults(results: Bundle?) {
            if (!active || waiting) return
            active = false
            val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                .map(SpeechHints::withoutTrailingFillers)
                .filter { it.isNotEmpty() }
            val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.toList().orEmpty()
            if (texts.isEmpty()) {
                onEvent(SpeechEvent.Error(SpeechError.NO_MATCH))
            } else {
                onEvent(SpeechEvent.Final(texts, scores))
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!text.isNullOrBlank()) emit(SpeechEvent.Partial(text))
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        private fun emit(event: SpeechEvent) {
            if (!active || waiting) return
            opened = true
            onEvent(event)
        }
    }

    companion object {
        const val LANGUAGE = "he-IL"
        const val LEGACY_LANGUAGE = "iw-IL"
        const val MAX_RESULTS = 5
        const val MAX_BIASING = 100
        private const val RETRY_MS = 300L
        private const val TAG = "SpeechInput"

        fun recognizerIntent(language: String = LANGUAGE, biasing: List<String> = emptyList()): Intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, MAX_RESULTS)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && biasing.isNotEmpty()) {
                    putStringArrayListExtra(
                        RecognizerIntent.EXTRA_BIASING_STRINGS,
                        ArrayList(biasing.distinct().take(MAX_BIASING)),
                    )
                }
            }
    }
}
