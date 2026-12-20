package io.github.efrul.ozersheli.stt

import android.app.Application
import android.media.AudioManager
import android.os.Looper
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.AssistantSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioTrack
import kotlin.math.abs

/** The sound and the vibration when listening starts and ends (docs/platform/speech.md §4.1, the use review, U9). */
class CuedSpeechTest {
    private class FakeSpeech : SpeechPort {
        lateinit var onEvent: (SpeechEvent) -> Unit

        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
            this.onEvent = onEvent
        }

        override fun stop() = Unit

        override fun cancel() = Unit

        override fun release() = Unit
    }

    private val cues = mutableListOf<String>()
    private val cue = object : ListeningCue {
        override fun started() {
            cues += "start"
        }

        override fun ended() {
            cues += "end"
        }
    }
    private val engine = FakeSpeech()
    private val speech = CuedSpeech(engine, cue)
    private val heard = mutableListOf<SpeechEvent>()

    /** Listens, with the engine reporting [events], and returns the cues that were given. */
    private fun listen(vararg events: SpeechEvent): List<String> {
        cues.clear()
        speech.start(emptyList()) { heard += it }
        events.forEach { engine.onEvent(it) }
        return cues.toList()
    }

    @Test
    fun `one at the start and one at the end, however many events there are`() {
        val events = arrayOf(
            SpeechEvent.Ready,
            SpeechEvent.Level(0.1f),
            SpeechEvent.Speaking,
            SpeechEvent.Partial("מה השעה"),
            SpeechEvent.Ended,
            SpeechEvent.Level(0f),
            SpeechEvent.Final(listOf("מה השעה"), emptyList()),
        )
        assertEquals(listOf("start", "end"), listen(*events))
        assertEquals("the events pass through", events.toList(), heard)
        // Silence, and an engine that says neither that it is ready nor that the speech ended.
        assertEquals(listOf("start", "end"), listen(SpeechEvent.Ready, SpeechEvent.Error(SpeechError.NO_MATCH)))
        assertEquals(
            listOf("start", "end"),
            listen(SpeechEvent.Level(0.2f), SpeechEvent.Final(listOf("שלום"), emptyList())),
        )
    }

    @Test
    fun `nothing for a microphone that never opened, and no start in the middle of a word`() {
        assertEquals(emptyList<String>(), listen(SpeechEvent.Error(SpeechError.NO_ENGINE)))
        assertEquals(
            listOf("end"),
            listen(SpeechEvent.Partial("מה"), SpeechEvent.Ready, SpeechEvent.Final(listOf("מה השעה"), emptyList())),
        )
    }

    @Test
    fun `an end for whoever closes it, once`() {
        listen(SpeechEvent.Ready)
        speech.cancel()
        speech.release()
        assertEquals(listOf("start", "end"), cues)
        listen()
        speech.cancel()
        assertEquals("closed before it opened", emptyList<String>(), cues)
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AndroidListeningCueTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val audio = app.getSystemService(AudioManager::class.java)
    private val vibrator = shadowOf(app.getSystemService(VibratorManager::class.java).defaultVibrator)
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private var settings = AssistantSettings()
    private val cue = AndroidListeningCue(app, scope) { settings }
    private var played = 0
    private val track = ShadowAudioTrack.OnAudioDataWrittenListener { _, _, _ -> played++ }

    @Before
    fun setUp() {
        ShadowAudioTrack.addAudioDataListener(track)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
    }

    @After
    fun tearDown() {
        ShadowAudioTrack.removeAudioDataListener(track)
        scope.cancel()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `a sound unless it is turned off, and a vibration only once it is turned on`() {
        cue.started()
        idle()
        assertEquals(1, played)
        assertNull("no vibration until it is asked for", vibrator.pattern)

        settings = AssistantSettings(listeningSound = false, listeningVibration = true)
        cue.started()
        idle()
        assertEquals(1, played)
        assertArrayEquals("one pulse at the start", longArrayOf(0, 40), vibrator.pattern)
        cue.ended()
        idle()
        assertArrayEquals("two at the end", longArrayOf(0, 40, 90, 40), vibrator.pattern)
    }

    @Test
    fun `with the phone on silent only the vibration is left`() {
        settings = AssistantSettings(listeningSound = true, listeningVibration = true)
        for (mode in listOf(AudioManager.RINGER_MODE_SILENT, AudioManager.RINGER_MODE_VIBRATE)) {
            audio.ringerMode = mode
            cue.ended()
            idle()
            assertEquals("mode $mode", 0, played)
            assertArrayEquals(longArrayOf(0, 40, 90, 40), vibrator.pattern)
        }
    }

    @Test
    fun `the chimes are short, quiet and start and end in silence`() {
        for (chime in listOf(Chime.START, Chime.END)) {
            val millis = chime.size * 1000 / Chime.RATE
            assertTrue("$millis ms", millis in 200..350)
            val peak = chime.maxOf { abs(it.toInt()) }
            assertTrue("peak $peak", peak in 3_000..Short.MAX_VALUE / 4)
            assertEquals(0, chime.first().toInt())
            assertEquals(0, chime.last().toInt())
            // No click: the wave never jumps between two samples by more than a tone this quiet can move.
            assertTrue(chime.toList().zipWithNext().all { (a, b) -> abs(a - b) < 1_000 })
        }
        assertEquals("the same notes the other way around", Chime.START.size, Chime.END.size)
    }
}
