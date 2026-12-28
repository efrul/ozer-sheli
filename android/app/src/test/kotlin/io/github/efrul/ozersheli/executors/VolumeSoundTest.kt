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
import kotlin.math.roundToInt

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
    fun `the media goes by the steps or the percent that were said`() = runTest {
        val media = AudioManager.STREAM_MUSIC
        suspend fun ask(vararg args: Pair<String, Any?>) = VolumeAdjust(app).invoke(mapOf(*args), context)
        audio.setStreamVolume(media, 2, 0)
        ask("direction" to "up", "by" to "", "steps" to "1")
        assertEquals(3, audio.getStreamVolume(media))
        val moved = ask("direction" to "up", "by" to "", "steps" to "2")
        assertEquals(5, audio.getStreamVolume(media))
        moved.undo!!.invoke()
        assertEquals(3, audio.getStreamVolume(media))
        // A fifth of the whole range, and not down to 20.
        val fifth = (audio.getStreamMaxVolume(media) * 0.2).roundToInt()
        audio.setStreamVolume(media, fifth + 2, 0)
        ask("direction" to "down", "by" to 20.0, "steps" to "1")
        assertEquals(2, audio.getStreamVolume(media))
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
