package io.github.efrul.ozersheli.stt

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.time.Duration

/** What [SpeechInput] does when the engine fails, and above all when the connection to it breaks (#154). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SpeechInputTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val speech = SpeechInput(context, SpeechEngines(context))
    private val heard = mutableListOf<SpeechEvent>()

    @Before
    fun installEngine() {
        val engine = ComponentName("com.example.speech", "com.example.speech.Engine")
        shadowOf(context.packageManager).run {
            addServiceIfNotPresent(engine)
            addIntentFilterForService(engine, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        }
    }

    private val latest: SpeechRecognizer get() = ShadowSpeechRecognizer.getLatestSpeechRecognizer()

    private fun listen(): SpeechRecognizer {
        speech.start(emptyList()) { heard += it }
        idle()
        return latest
    }

    private fun idle(millis: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun SpeechRecognizer.fail(code: Int) {
        shadowOf(this).triggerOnError(code)
        idle()
    }

    private fun SpeechRecognizer.ready() {
        shadowOf(this).triggerOnReadyForSpeech(Bundle())
        idle()
    }

    private fun SpeechRecognizer.say(words: String) {
        val results = Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(words))
        }
        shadowOf(this).triggerOnResults(results)
        idle()
    }

    private fun final(words: String) = SpeechEvent.Final(listOf(words), emptyList())

    private val disconnected = SpeechEvent.Error(SpeechError.DISCONNECTED)

    @Test
    fun `a broken connection is made anew, and no error is told`() {
        for (code in listOf(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_SERVER)) {
            heard.clear()
            val broken = listen()
            broken.fail(code)
            assertTrue("$code: the broken one is let go", shadowOf(broken).isDestroyed)
            idle(RETRY)
            assertNotSame("$code", broken, latest)
            latest.ready()
            latest.say("מה השעה")
            assertEquals("$code", listOf(SpeechEvent.Ready, final("מה השעה")), heard)
        }
    }

    @Test
    fun `a connection that breaks again is told once, and not kept for the next time`() {
        listen().fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        idle(RETRY)
        val second = latest
        second.fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        idle(RETRY)
        assertEquals(listOf<SpeechEvent>(disconnected), heard)
        assertTrue(shadowOf(second).isDestroyed)
        assertSame("it does not go on trying", second, latest)

        heard.clear()
        val next = listen()
        assertNotSame(second, next)
        next.fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        idle(RETRY)
        assertEquals("the next time has its own retry", emptyList<SpeechEvent>(), heard)
        latest.say("שלום")
        assertEquals(listOf(final("שלום")), heard)
    }

    @Test
    fun `a connection that breaks once the microphone opened is told, as words were lost`() {
        val broken = listen()
        broken.ready()
        broken.fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        idle(RETRY)
        assertEquals(listOf(SpeechEvent.Ready, disconnected), heard)
        assertTrue(shadowOf(broken).isDestroyed)
        assertNotSame(broken, listen())
    }

    @Test
    fun `too many connections are not answered with one more`() {
        val full = listen()
        full.fail(SpeechRecognizer.ERROR_TOO_MANY_REQUESTS)
        idle(RETRY)
        assertEquals(listOf<SpeechEvent>(disconnected), heard)
        assertSame(full, latest)
    }

    @Test
    fun `closing the microphone before the retry keeps it closed`() {
        val stopped = listen()
        stopped.fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        speech.stop()
        idle(RETRY)
        assertEquals(listOf<SpeechEvent>(SpeechEvent.Error(SpeechError.NO_MATCH)), heard)
        assertSame(stopped, latest)

        heard.clear()
        val cancelled = listen()
        cancelled.fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        speech.cancel()
        idle(RETRY)
        assertEquals(emptyList<SpeechEvent>(), heard)
        assertSame(cancelled, latest)
    }

    @Test
    fun `a listening that starts before the retry is not started twice`() {
        listen().fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        val second = listen()
        val asked = shadowOf(second).lastRecognizerIntent
        idle(RETRY)
        assertSame(second, latest)
        assertSame(asked, shadowOf(second).lastRecognizerIntent)
        second.say("שלום")
        assertEquals(listOf(final("שלום")), heard)
    }

    @Test
    fun `a busy engine is tried once more, on the same connection`() {
        val busy = listen()
        busy.fail(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        idle(RETRY)
        assertEquals(emptyList<SpeechEvent>(), heard)
        busy.fail(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        assertEquals(listOf<SpeechEvent>(SpeechEvent.Error(SpeechError.BUSY)), heard)
        assertSame(busy, latest)
        assertFalse(shadowOf(busy).isDestroyed)
    }

    @Test
    fun `the log has the code of the error`() {
        listen().fail(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        assertEquals(
            listOf("Speech error 11, the microphone did not open"),
            ShadowLog.getLogsForTag("SpeechInput").map { it.msg },
        )
    }

    private companion object {
        /** A little more than the wait before a retry. */
        const val RETRY = 350L
    }
}
