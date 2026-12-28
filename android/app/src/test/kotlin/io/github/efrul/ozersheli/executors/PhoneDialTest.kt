package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.telecom.TelecomManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.Failures
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.MissingAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `phone.dial` and the "חיוג ישיר" setting: the dialer, a call right away, and emergency numbers. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PhoneDialTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T08:00"))
    private var directCalls = false
    private val dial = PhoneDial(app) { directCalls }

    @Before
    fun setUp() {
        // The builtin starts the call on the main thread, which Robolectric's paused looper would never run.
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val dialer = ComponentName("com.example.dialer", "com.example.dialer.Dial")
        val packages = shadowOf(app.packageManager)
        packages.addActivityIfNotPresent(dialer)
        for (action in listOf(Intent.ACTION_DIAL, Intent.ACTION_CALL)) {
            val filter = IntentFilter(action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("tel")
            }
            packages.addIntentFilterForActivity(dialer, filter)
        }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun started(): Intent = shadowOf(app).nextStartedActivity

    @Test
    fun `with the setting off the dialer opens`() = runTest {
        val result = dial.invoke(mapOf("number" to "050-123-4567"), context)
        assertTrue(result.error, result.ok)
        assertEquals("פתחתי חיוג", result.data["action"])
        assertEquals(Intent.ACTION_DIAL, started().action)
    }

    @Test
    fun `with the setting on the call goes out at once, once calling is allowed`() = runTest {
        directCalls = true
        val denied = dial.invoke(mapOf("number" to "0501234567"), context)
        assertFalse(denied.ok)
        assertEquals(Manifest.permission.CALL_PHONE, MissingAccess.permission(denied.error))

        shadowOf(app).grantPermissions(Manifest.permission.CALL_PHONE)
        val called = dial.invoke(mapOf("number" to "0501234567"), context)
        assertTrue(called.error, called.ok)
        assertEquals("התקשרתי", called.data["action"])
        val intent = started()
        assertEquals(Intent.ACTION_CALL, intent.action)
        assertEquals("tel:0501234567", intent.dataString)
    }

    @Test
    fun `on the speaker when it was asked for`() = runTest {
        val extra = TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE
        val result = dial.invoke(mapOf("number" to "0501234567", "name" to "אמא", "speaker" to "true"), context)
        assertEquals("פתחתי חיוג לאמא ברמקול.", result.data["text"])
        assertTrue(started().getBooleanExtra(extra, false))
        dial.invoke(mapOf("number" to "0501234567", "speaker" to "false"), context)
        assertFalse(started().hasExtra(extra))
    }

    @Test
    fun `digits are pressed after a pause, written or said`() = runTest {
        suspend fun dialed(digits: String): String? {
            val result = dial.invoke(mapOf("number" to "*2700", "digits" to digits), context)
            return if (result.ok) started().data!!.schemeSpecificPart else result.error
        }
        assertEquals("*2700,,3", dialed("3"))
        assertEquals("*2700,,012", dialed("012"))
        assertEquals("*2700,,3", dialed("שלוש"))
        assertEquals("*2700", dialed(""))
        assertEquals("*2700,,123", dialed("אחת שתיים שלוש"))
        assertEquals("*2700,,34", dialed("שלוש ואז ארבע"))
        assertEquals("*2700,,05", dialed("אפס חמש"))
        assertEquals("*2700,,22", dialed("עשרים ושתיים"))
        assertEquals("not 202#", "*2700,,22#", dialed("עשרים ושתיים סולמית"))
        assertEquals("*2700,,121", dialed("שתים עשרה ואז אחת"))
        assertEquals("*2700,,202", dialed("עשרים ואז שתיים"))
        assertEquals("*2700,,*", dialed("כוכבית"))
        assertEquals("*2700,,5#", dialed("5 וסולמית"))
        assertEquals("not 15", "bad digits", dialed("1 אחרי 5 שניות"))
        assertEquals("bad digits", dialed("משהו"))
        assertEquals(R.string.fail_press_digits, Failures.text("bad digits"))
    }

    @Test
    fun `an extension of a contact's number is dialed after its pause`() = runTest {
        val result = dial.invoke(mapOf("number" to "03-5551234,,12"), context)
        assertEquals("פתחתי חיוג ל-03-555-1234.", result.data["text"])
        assertEquals("035551234,,12", started().data!!.schemeSpecificPart)
    }

    @Test
    fun `an emergency number always opens the dialer`() = runTest {
        directCalls = true
        shadowOf(app).grantPermissions(Manifest.permission.CALL_PHONE)
        val result = dial.invoke(mapOf("number" to "101", "direct" to false), context)
        assertTrue(result.ok)
        assertEquals(Intent.ACTION_DIAL, started().action)
    }
}
