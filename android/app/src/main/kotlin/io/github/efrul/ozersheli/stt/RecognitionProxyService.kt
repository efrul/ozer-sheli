package io.github.efrul.ozersheli.stt

import android.content.Intent
import android.os.Bundle
import android.os.RemoteException
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import io.github.efrul.ozersheli.OzerApp

/**
 * The recognition service a default assistant must declare (docs/platform/speech.md §6). It forwards each request to
 * the engine the user chose and returns its results. It never forwards to itself: [SpeechEngines.choose] skips our
 * package, which matters on Android 11 and lower, where this service is also the system recognizer.
 * `selectableAsDefault="false"` keeps it out of the system engine list on Android 12+.
 */
class RecognitionProxyService : RecognitionService() {
    private var delegate: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent, listener: Callback) {
        val engines = (application as OzerApp).graph.speechEngines
        val target = engines.choose()
        if (target == null) {
            safe { listener.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }
        delegate?.destroy()
        delegate = SpeechRecognizer.createSpeechRecognizer(this, target).apply {
            setRecognitionListener(Forwarder(listener))
            startListening(recognizerIntent)
        }
    }

    override fun onStopListening(listener: Callback) {
        delegate?.stopListening()
    }

    override fun onCancel(listener: Callback) {
        delegate?.cancel()
    }

    override fun onDestroy() {
        delegate?.destroy()
        delegate = null
        super.onDestroy()
    }

    private class Forwarder(private val callback: Callback) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = safe { callback.readyForSpeech(params ?: Bundle()) }

        override fun onBeginningOfSpeech() = safe { callback.beginningOfSpeech() }

        override fun onRmsChanged(rmsdB: Float) = safe { callback.rmsChanged(rmsdB) }

        override fun onBufferReceived(buffer: ByteArray?) = safe { if (buffer != null) callback.bufferReceived(buffer) }

        override fun onEndOfSpeech() = safe { callback.endOfSpeech() }

        override fun onError(error: Int) = safe { callback.error(error) }

        override fun onResults(results: Bundle?) = safe { callback.results(results ?: Bundle()) }

        override fun onPartialResults(partialResults: Bundle?) = safe {
            callback.partialResults(partialResults ?: Bundle())
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        /** The caller may be gone; there is nothing to do then. */
        inline fun safe(block: () -> Unit) {
            try {
                block()
            } catch (_: RemoteException) {
            }
        }
    }
}
