package io.github.efrul.ozersheli.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Reads answers aloud (docs/platform/speech.md §8). The controller talks to this, so tests can use a fake. */
interface SpeakerPort {
    /** Speaks [text], cutting off whatever was being said. */
    fun speak(text: String)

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
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    override fun speak(text: String) {
        if (text.isBlank()) return
        val engine = tts
        if (engine == null) {
            pending = text
            tts = TextToSpeech(context.applicationContext) { status -> onInit(status) }
            return
        }
        if (ready) engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE) else pending = text
    }

    private fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) return
        val result = engine.setLanguage(HEBREW)
        ready = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        val text = pending
        pending = null
        if (ready && text != null) engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
    }

    override fun stop() {
        pending = null
        tts?.stop()
    }

    override fun release() {
        pending = null
        tts?.shutdown()
        tts = null
        ready = false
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
