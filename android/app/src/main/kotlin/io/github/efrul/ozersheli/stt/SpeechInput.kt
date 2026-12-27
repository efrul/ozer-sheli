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
 * retried once as "iw-IL". Must be used on the main thread.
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
    private var active = false

    override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
        this.onEvent = onEvent
        this.biasing = biasing
        language = LANGUAGE
        retriedBusy = false
        retriedLanguage = false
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
        speech.startListening(recognizerIntent(language, biasing))
    }

    override fun stop() {
        if (active) recognizer?.stopListening()
    }

    override fun cancel() {
        active = false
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
            if (!active) return
            when {
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && !retriedBusy -> {
                    retriedBusy = true
                    handler.postDelayed({ if (active) begin(recognizerEngine) }, BUSY_RETRY_MS)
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
                    onEvent(SpeechEvent.Error(SpeechError.fromCode(error)))
                }
            }
        }

        override fun onResults(results: Bundle?) {
            if (!active) return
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
            if (active) onEvent(event)
        }
    }

    companion object {
        const val LANGUAGE = "he-IL"
        const val LEGACY_LANGUAGE = "iw-IL"
        const val MAX_RESULTS = 5
        const val MAX_BIASING = 100
        private const val BUSY_RETRY_MS = 300L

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
