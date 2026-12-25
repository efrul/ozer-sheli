package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.compose.runtime.BroadcastFrameClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.Response
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutoCloseTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** On a slow phone the window closed on "שקיעה ב-16:39" about when it was drawn. */
    @Test
    fun `the time to read an answer starts once it is drawn`() = runTest {
        val answer = Response.Done("השעה 23:18", null).toResultUi("מה השעה")
        val frames = BroadcastFrameClock()
        val reading = launch(frames) { awaitRead(app, answer) }

        advanceTimeBy(AUTO_CLOSE_MAX_MS)
        assertFalse("closes before it is drawn", reading.isCompleted)

        repeat(2) {
            runCurrent()
            frames.sendFrame(testScheduler.currentTime * NANOS)
        }
        runCurrent()
        advanceTimeBy(answer.readingMillis() - 1)
        assertFalse("closes before it can have been read", reading.isCompleted)
        advanceTimeBy(2)
        assertTrue("stays open", reading.isCompleted)
    }

    private companion object {
        const val NANOS = 1_000_000L
    }
}
