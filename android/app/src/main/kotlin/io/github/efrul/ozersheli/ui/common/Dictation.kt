package io.github.efrul.ozersheli.ui.common

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort

/**
 * Dictating into a field (a note, a list, the name of an event; docs/design/screens.md §4): the words heard so far show
 * in [heard] as they come, and the final words go to [onText], which adds them. A speech error is kept in [error] until
 * the screen has shown it.
 *
 * A [long] one, into a note or a list, goes on over pauses until it is stopped: each part goes to [LongDictation.onSaid]
 * as it is said, with its marks and corrections ([DictatedWords]).
 */
class Dictation(
    private val speech: SpeechPort?,
    private val long: LongDictation? = null,
    private val onText: (String) -> Unit = {},
) {
    var listening by mutableStateOf(false)
        private set

    /** What was heard so far, while listening. */
    var heard by mutableStateOf("")
        private set

    /** Something was already written in this dictation, and the next words go on after it. */
    var goesOn by mutableStateOf(false)
        private set

    /** How loud the voice is now, 0 to 1. */
    var level by mutableFloatStateOf(0f)
        private set

    /** It was told to stop, and the last words are on their way. */
    private var ending = false

    @get:StringRes
    var error by mutableStateOf<Int?>(null)
        private set

    val available: Boolean get() = speech != null

    /** The microphone button: listens, or stops and keeps what was heard. */
    fun toggle() {
        if (listening) back() else listen()
    }

    private fun stop() {
        ending = true
        speech?.stop()
    }

    /** "Back" while it listens stops it and stays on the screen. A second one does not wait for the last words. */
    fun back() {
        if (ending) keep() else stop()
    }

    /** Ends at once, and what was heard so far is kept: the screen is being left. */
    fun keep() {
        if (!listening) return
        val words = lastHeard.trim()
        speech?.cancel()
        end()
        if (words.isNotEmpty()) write(words)
    }

    /** Writes [said], and says whether the dictation goes on after it. */
    private fun write(said: String): Boolean {
        val long = long
        if (long == null) {
            onText(said)
            return false
        }
        for (part in DictatedWords.read(said, long.rows())) {
            if (part == Dictated.Stop) return false
            long.onSaid(if (part is Dictated.Words) part.copy(first = !goesOn) else part)
            goesOn = true
        }
        return true
    }

    private fun end() {
        listening = false
        ending = false
        heard = ""
        lastHeard = ""
        level = 0f
    }

    /** What the engine said last, before [DictatedWords.shown] made it [heard]. */
    private var lastHeard = ""

    /** Listens; the host has made sure of the microphone permission. */
    fun listen() {
        val speech = speech ?: return
        end()
        listening = true
        goesOn = false
        error = null
        speech.start(emptyList()) { event ->
            when (event) {
                is SpeechEvent.Partial -> {
                    lastHeard = event.text
                    heard = if (long == null) event.text else DictatedWords.shown(event.text)
                }

                is SpeechEvent.Level -> level = event.value

                is SpeechEvent.Piece -> {
                    heard = ""
                    lastHeard = ""
                    val best = event.hypotheses.firstOrNull { it.isNotBlank() }
                    if (best != null && !write(best.trim())) {
                        speech.cancel()
                        end()
                    }
                }

                is SpeechEvent.Final -> {
                    end()
                    val best = event.hypotheses.firstOrNull { it.isNotBlank() }
                    if (best != null) write(best.trim()) else silent()
                }

                is SpeechEvent.Error -> {
                    end()
                    if (event.error == SpeechError.NO_MATCH) silent() else error = event.error.message
                }

                SpeechEvent.Ready, SpeechEvent.Speaking, SpeechEvent.Ended -> Unit
            }
        }
    }

    /** Nothing was heard, which is worth telling only when nothing was heard before it either. */
    private fun silent() {
        if (!goesOn) error = SpeechError.NO_MATCH.message
    }

    fun denied() {
        error = SpeechError.PERMISSION.message
    }

    fun errorShown() {
        error = null
    }

    fun release() {
        keep()
        speech?.release()
    }
}

/** A dictation that goes on over pauses. In [rows], as in a list, "זהו" ends it too. */
class LongDictation(val rows: () -> Boolean = { false }, val onSaid: (Dictated) -> Unit)

/** The [state] of a screen's dictation, and its microphone button, which asks for the permission first. */
class DictationHost(val state: Dictation, val toggle: () -> Unit)

/**
 * Listens as the screen opens, once, when it was opened for that ([asked]) and it is [ready]: what is dictated into was
 * read, and the phone is unlocked. When that is much later, the phone was unlocked for something else.
 */
@Composable
fun DictateAtOnce(dictation: DictationHost, asked: Boolean, ready: Boolean) {
    var waiting by rememberSaveable { mutableStateOf(asked) }
    val since = rememberSaveable { SystemClock.elapsedRealtime() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(waiting && ready) {
        if (!waiting || !ready) return@LaunchedEffect
        lifecycle.withResumed { }
        waiting = false
        val soon = SystemClock.elapsedRealtime() - since < UNLOCKED_WITHIN_MS
        if (soon && !dictation.state.listening) dictation.toggle()
    }
}

private const val UNLOCKED_WITHIN_MS = 60_000L

/**
 * Makes the speech input of a field that is dictated into, for one phrase or for a long dictation; null, as outside the
 * app, where nothing listens.
 */
val LocalSpeechInput = staticCompositionLocalOf<(long: Boolean) -> SpeechPort?> { { null } }

/** A dictation of one phrase, into a field of one line. */
@Composable
fun rememberDictation(onText: (String) -> Unit): DictationHost {
    val speech = LocalSpeechInput.current
    val said by rememberUpdatedState(onText)
    return rememberMade { Dictation(speech(false)) { said(it) } }
}

/**
 * A long dictation: it goes on until it is stopped, and meanwhile the screen stays on. In [rows] each thing said is an
 * item of its own.
 */
@Composable
fun rememberLongDictation(rows: Boolean, onSaid: (Dictated) -> Unit): DictationHost {
    val speech = LocalSpeechInput.current
    val said by rememberUpdatedState(onSaid)
    val inRows by rememberUpdatedState(rows)
    val host = rememberMade { Dictation(speech(true), LongDictation({ inRows }) { said(it) }) }
    val view = LocalView.current
    DisposableEffect(host.state.listening) {
        view.keepScreenOn = host.state.listening
        onDispose { view.keepScreenOn = false }
    }
    // The microphone does not stay open behind another app, nor under the assistant's activity, which only pauses this
    // one: its request would be written here, and it would not hear it itself.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { host.state.keep() }
    return host
}

/**
 * A dictation through [LocalSpeechInput] for as long as the screen is there; it tells its own errors, and one "back"
 * while it listens only ends it.
 */
@Composable
private fun rememberMade(make: () -> Dictation): DictationHost {
    val context = LocalContext.current
    val dictation = remember { make() }
    DisposableEffect(dictation) { onDispose { dictation.release() } }
    BackHandler(enabled = dictation.listening, onBack = dictation::back)
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) dictation.listen() else dictation.denied()
    }
    LaunchedEffect(dictation.error) {
        dictation.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            dictation.errorShown()
        }
    }
    return remember(dictation) {
        DictationHost(dictation) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (dictation.listening || granted) dictation.toggle() else mic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
