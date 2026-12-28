package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.Locality
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Fix
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PhoneHeading
import io.github.efrul.ozersheli.platform.PositionSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import kotlin.math.cos
import kotlin.math.sin

/** Which way the phone faces, and where a town is from there. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CompassReadTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-28T10:00"))
    private val towns =
        listOf(Locality("אילת", 29.55805, 34.94821, 52_000), Locality("חיפה", 32.81841, 34.9885, 285_000))

    /** Tel Aviv. */
    private val here = object : PositionSource {
        override suspend fun current() = PositionSource.Result.Found(Fix(32.0809, 34.7806, 12f, 0))
    }

    private suspend fun ask(faces: Float?, toward: String? = null, from: PositionSource = here) =
        CompassRead({ faces }, from) { towns }.invoke(mapOf("toward" to toward), context)

    @Test
    fun `which way the phone faces, and the north`() = runTest {
        assertEquals("הטלפון פונה לצפון. הצפון ישר קדימה.", ask(358f).data["text"])
        assertEquals("הטלפון פונה למזרח. הצפון משמאל.", ask(92f).data["text"])
        assertEquals("הטלפון פונה לדרום־מערב. הצפון מאחור ומימין.", ask(225f).data["text"])
        assertFalse("no compass", ask(null).ok)
    }

    @Test
    fun `where a town is from here`() = runTest {
        val jerusalem = ask(0f, "ירושלים")
        assertEquals("ירושלים בכיוון דרום־מזרח: מאחור ומימין.", jerusalem.data["text"])
        assertEquals("ירושלים בכיוון דרום־מזרח: ישר קדימה.", ask(128f, "ירושלים").data["text"])
        assertEquals("חיפה בכיוון צפון: קדימה ומשמאל.", ask(60f, "חיפה").data["text"])
        assertFalse(ask(0f, "אטלנטיס").ok)
        val closed = object : PositionSource {
            override suspend fun current() = PositionSource.Result.Missing(NoFix.PERMISSION)
        }
        assertEquals("permission android.permission.ACCESS_FINE_LOCATION", ask(0f, "חיפה", closed).error)
    }

    @Test
    fun `a phone faces where its top points, and one that is held up where its back looks`() {
        // Turned about the axis to the sky: to the east is a quarter clockwise, so -90 degrees.
        fun flat(degrees: Double) =
            Math.toRadians(-degrees / 2).let { floatArrayOf(0f, 0f, sin(it).toFloat(), cos(it).toFloat()) }
        assertEquals(0f, PhoneHeading.headingOf(flat(0.0)), 1f)
        assertEquals(90f, PhoneHeading.headingOf(flat(90.0)), 1f)
        // Held up, with its screen to the south: its back looks north.
        val up = Math.toRadians(45.0)
        assertEquals(
            0f,
            (PhoneHeading.headingOf(floatArrayOf(sin(up).toFloat(), 0f, 0f, cos(up).toFloat())) + 1) % 360,
            2f,
        )
    }
}
