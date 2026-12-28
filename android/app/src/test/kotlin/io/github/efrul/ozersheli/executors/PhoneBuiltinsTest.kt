package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.OngoingCall
import io.github.efrul.ozersheli.platform.PhoneCall
import io.github.efrul.ozersheli.platform.PhoneKeys
import io.github.efrul.ozersheli.platform.RootShell
import io.github.efrul.ozersheli.platform.ShellResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.LocalDateTime

/** `phone.end` ("לסיים את השיחה") and `screen.off` ("לכבות את המסך"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PhoneBuiltinsTest {
    private val now = BuiltinContext(LocalDateTime.parse("2026-12-28T10:00"))
    private val app: Application = ApplicationProvider.getApplicationContext()

    private class Root(var available: Boolean = true, var works: Boolean = true) : RootShell {
        val ran = mutableListOf<String>()

        override fun available() = available

        override suspend fun run(command: String): ShellResult {
            ran += command
            return ShellResult(works, "")
        }
    }

    private class Call(var state: OngoingCall.State, var allowed: Boolean = true, var ends: Boolean = true) :
        OngoingCall {
        var asked = 0

        override fun state() = state

        override suspend fun allowed() = allowed

        override suspend fun end(): Boolean {
            asked++
            return ends
        }

        override suspend fun answer(): Boolean {
            asked++
            return ends
        }
    }

    private val BuiltinResult.text get() = data["text"]

    @Test
    fun `a call is ended, a ringing one is turned down, and none is none`() = runTest {
        val call = Call(OngoingCall.State.TALKING)
        assertEquals("סיימתי את השיחה.", PhoneEnd(call).invoke(emptyMap(), now).text)
        call.state = OngoingCall.State.RINGING
        assertEquals("דחיתי את השיחה.", PhoneEnd(call).invoke(emptyMap(), now).text)
        call.state = OngoingCall.State.NONE
        assertEquals("אין שיחה עכשיו.", PhoneEnd(call).invoke(emptyMap(), now).text)
        assertEquals("only calls that go on", 2, call.asked)
    }

    @Test
    fun `without the permission the card asks for it, and a dry run ends nothing`() = runTest {
        val call = Call(OngoingCall.State.TALKING, allowed = false)
        assertEquals(
            MissingAccess.reason(Manifest.permission.ANSWER_PHONE_CALLS),
            PhoneEnd(call).invoke(emptyMap(), now).error,
        )
        assertTrue(PhoneEnd(call).invoke(emptyMap(), now.copy(dryRun = true)).error == null)
        assertEquals(0, call.asked)
    }

    @Test
    fun `a ringing call is answered, and nothing else is`() = runTest {
        val call = Call(OngoingCall.State.RINGING)
        assertEquals("עניתי לשיחה.", PhoneAnswer(call).invoke(emptyMap(), now).text)
        call.ends = false
        assertEquals(false, PhoneAnswer(call).invoke(emptyMap(), now).data["done"])
        call.allowed = false
        assertEquals(
            MissingAccess.reason(Manifest.permission.ANSWER_PHONE_CALLS),
            PhoneAnswer(call).invoke(emptyMap(), now).error,
        )
        call.state = OngoingCall.State.TALKING
        assertEquals("אין שיחה שמצלצלת עכשיו.", PhoneAnswer(call).invoke(emptyMap(), now).text)
        assertEquals(2, call.asked)
    }

    @Test
    fun `a call that another app keeps is ended there`() = runTest {
        val result = PhoneEnd(Call(OngoingCall.State.TALKING, ends = false)).invoke(emptyMap(), now)
        assertEquals(false, result.data["done"])
        assertTrue(result.text.toString(), "וואטסאפ" in result.text.toString())
    }

    @Test
    fun `the state is that of the phone's sound, and root ends a call without the permission`() = runTest {
        val root = Root()
        var enabled = false
        val call = PhoneCall(app, root, { enabled })
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        assertEquals(OngoingCall.State.NONE, call.state())
        audio.mode = AudioManager.MODE_RINGTONE
        assertEquals(OngoingCall.State.RINGING, call.state())
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        assertEquals(OngoingCall.State.TALKING, call.state())

        assertFalse(call.allowed())
        assertFalse(call.end())
        assertEquals(emptyList<String>(), root.ran)
        enabled = true
        assertTrue(call.allowed())
        assertFalse("a call of another app", call.end())
        assertEquals(emptyList<String>(), root.ran)
        audio.mode = AudioManager.MODE_IN_CALL
        assertTrue(call.end())
        assertEquals(listOf(PhoneKeys.END_CALL), root.ran)
        shadowOf(app).grantPermissions(Manifest.permission.ANSWER_PHONE_CALLS)
        enabled = false
        assertTrue("by the permission", call.allowed())
    }

    /** The phone's sound says nothing of a call that rings without one: "אין שיחה עכשיו" was said while it rang. */
    @Test
    fun `on silent the state of the calls tells of one that rings, and without it the call is tried`() = runTest {
        val root = Root()
        val call = PhoneCall(app, root, { true })
        app.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertEquals(OngoingCall.State.UNHEARD, call.state())
        // The keys that root presses do another thing when there is no call.
        assertFalse(call.end())
        assertFalse(call.answer())
        assertEquals(emptyList<String>(), root.ran)

        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE)
        assertEquals(OngoingCall.State.NONE, call.state())
        shadowOf(app.getSystemService(TelephonyManager::class.java)).setCallState(TelephonyManager.CALL_STATE_RINGING)
        assertEquals(OngoingCall.State.RINGING, call.state())

        val unheard = Call(OngoingCall.State.UNHEARD)
        assertEquals("עניתי לשיחה.", PhoneAnswer(unheard).invoke(emptyMap(), now).text)
        assertEquals("דחיתי את השיחה.", PhoneEnd(unheard).invoke(emptyMap(), now).text)
        unheard.ends = false
        assertEquals("אין שיחה שמצלצלת עכשיו.", PhoneAnswer(unheard).invoke(emptyMap(), now).text)
        assertEquals("אין שיחה עכשיו.", PhoneEnd(unheard).invoke(emptyMap(), now).text)
    }

    @Test
    fun `before Android 9 no permission is asked for, as none ends a call`() = runTest {
        val sdk = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", Build.VERSION_CODES.O_MR1)
        try {
            val call = PhoneCall(app, Root(), { false })
            assertTrue(call.allowed())
            assertFalse(call.end())
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
        }
    }

    @Test
    fun `the screen goes off only as root`() = runTest {
        val root = Root()
        assertEquals(ScreenOff.NEEDS_ROOT, ScreenOff(root) { false }.invoke(emptyMap(), now).error)
        assertEquals(emptyList<String>(), root.ran)
        assertEquals("כיביתי את המסך.", ScreenOff(root) { true }.invoke(emptyMap(), now).text)
        assertEquals(listOf(PhoneKeys.SCREEN_OFF), root.ran)
        root.works = false
        assertEquals("screen.off: root_failed", ScreenOff(root) { true }.invoke(emptyMap(), now).error)
        root.available = false
        assertEquals(ScreenOff.NEEDS_ROOT, ScreenOff(root) { true }.invoke(emptyMap(), now).error)
    }
}
