package io.github.efrul.ozersheli.executors

import android.app.Application
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** "תגבירו את הצלצול" changes the volume of the ring, and not of the media (`volume.sound`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VolumeSoundTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val audio = app.getSystemService(AudioManager::class.java)
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-28T10:00"))
    private val sound = VolumeSound(app)

    @Test
    fun `the ring goes up, and undo puts it back`() = runTest {
        audio.setStreamVolume(AudioManager.STREAM_RING, 2, 0)
        val result = sound.invoke(mapOf("sound" to "ring", "direction" to "up", "level" to ""), context)
        assertEquals("עוצמת הצלצול עכשיו ${result.data["level"]}%.", result.data["text"])
        assertEquals(4, audio.getStreamVolume(AudioManager.STREAM_RING))
        result.undo!!.invoke()
        assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_RING))
    }

    @Test
    fun `the ring goes to its loudest, and at its lowest it is still heard`() = runTest {
        suspend fun ask(extreme: String) = sound.invoke(mapOf("sound" to "ring", "extreme" to extreme), context).data
        assertEquals("עוצמת הצלצול עכשיו 100%.", ask("max")["text"])
        assertTrue((ask("min")["level"] as Number).toInt() in 1..20)
    }

    @Test
    fun `the alarm goes to a level, the media stays, and an unknown sound changes nothing`() = runTest {
        // Robolectric's adjustStreamVolume moves every stream, so that only the alarm changes is checked with a level.
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0)
        val result = sound.invoke(mapOf("sound" to "alarm", "level" to 100), context)
        assertEquals("עוצמת השעון המעורר עכשיו 100%.", result.data["text"])
        assertEquals(
            audio.getStreamMaxVolume(AudioManager.STREAM_ALARM),
            audio.getStreamVolume(AudioManager.STREAM_ALARM),
        )
        assertEquals(3, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertFalse(sound.invoke(mapOf("sound" to "bell", "direction" to "up"), context).ok)
    }
}
