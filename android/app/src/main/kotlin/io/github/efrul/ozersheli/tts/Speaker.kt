package io.github.efrul.ozersheli.tts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Reads answers aloud (docs/platform/speech.md §8). The controller talks to this, so tests can use a fake. */
interface SpeakerPort {
    /**
     * Speaks [text], cutting off whatever was being said. [onDone] follows on the main thread once it was said, or at
     * once when it cannot be (no Hebrew voice); not when [stop] or another text cut it off. Its `cutOff` says that
     * another app did, as a screen reader that speaks with the same engine.
     */
    fun speak(text: String, onDone: (cutOff: Boolean) -> Unit = {})

    /** Stops speaking, for example when the user starts a new request. */
    fun stop()

    fun release()
}

/**
 * The system's text-to-speech engine with a Hebrew voice (`he-IL`). It starts on first use, so an assistant that is
 * never asked by voice never binds the engine. When no Hebrew voice is installed it says nothing: the card already
 * shows the answer.
 */
class AndroidSpeaker(private val context: Context) : SpeakerPort {
    private class Reply(val id: String, val text: String, val onDone: (cutOff: Boolean) -> Unit)

    private enum class Engine { NONE, STARTING, READY, SILENT }

    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var engine = Engine.NONE
    private var count = 0

    /** What is being said, or waits for the engine to start. */
    private var current: Reply? = null

    override fun speak(text: String, onDone: (cutOff: Boolean) -> Unit) {
        val reply = Reply("$UTTERANCE-${count++}", text, onDone)
        current = reply
        when (engine) {
            Engine.NONE -> {
                engine = Engine.STARTING
                tts = TextToSpeech(context.applicationContext) { status -> onInit(status) }
            }

            Engine.STARTING -> Unit

            Engine.READY, Engine.SILENT -> say(reply)
        }
    }

    private fun onInit(status: Int) {
        if (engine != Engine.STARTING) return
        // Null on a phone without any engine: that answer comes from within the constructor.
        val speech = tts?.takeIf { status == TextToSpeech.SUCCESS && it.hasHebrew() }
        speech?.setAudioAttributes(AssistantAudio.SPEECH)
        speech?.setOnUtteranceProgressListener(progress)
        engine = if (speech != null) Engine.READY else Engine.SILENT
        current?.let(::say)
    }

    private fun TextToSpeech.hasHebrew(): Boolean =
        setLanguage(HEBREW).let { it != TextToSpeech.LANG_MISSING_DATA && it != TextToSpeech.LANG_NOT_SUPPORTED }

    private fun say(reply: Reply) {
        val said = engine == Engine.READY && reply.text.isNotBlank() &&
            tts?.speak(reply.text, TextToSpeech.QUEUE_FLUSH, null, reply.id) == TextToSpeech.SUCCESS
        if (!said) finished(reply.id)
    }

    /** [id] was said, or never will be. The engine answers on a thread of its own. */
    private fun finished(id: String?, cutOff: Boolean = false) {
        handler.post {
            val reply = current?.takeIf { it.id == id } ?: return@post
            current = null
            reply.onDone(cutOff)
        }
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) = finished(utteranceId)

        @Deprecated("Android 5 and later call onError(String, Int)")
        override fun onError(utteranceId: String?) = finished(utteranceId)

        override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)

        /** Also after [stop] and a new text, when it is no longer the [current] one. */
        override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId, cutOff = true)
    }

    override fun stop() {
        current = null
        tts?.stop()
    }

    override fun release() {
        current = null
        tts?.shutdown()
        tts = null
        engine = Engine.NONE
    }

    private companion object {
        val HEBREW: Locale = Locale.forLanguageTag("he-IL")
        const val UTTERANCE = "ozer-reply"
    }
}

/** What is said aloud for an answer: the card's text without emoji, symbols the voice would spell, or markup. */
object SpokenText {
    private val EMOJI =
        Regex("[\\x{1F000}-\\x{1FAFF}\\x{2300}-\\x{23FF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}]")
    private val PREFIX_HYPHEN = Regex("(?<=(^|\\s)[ובלמהכש]{1,2})-(?=\\d)")
    private val SPACES = Regex("\\s+")
    private val MIDDOT = Regex("\\s*·\\s*")

    fun of(say: String?): String {
        if (say.isNullOrBlank()) return ""
        return say
            .replace(EMOJI, "")
            // "ב-08:00" is read "ב מינוס שמונה" by some voices; the prefix without the hyphen reads right.
            .replace(PREFIX_HYPHEN, "")
            .replace("%", " אחוז")
            .replace(MIDDOT, ", ")
            .replace("…", ".")
            .replace("*", "")
            .replace(SPACES, " ")
            .trim()
    }
}
