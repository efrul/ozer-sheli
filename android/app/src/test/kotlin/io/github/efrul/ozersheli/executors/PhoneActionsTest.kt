package io.github.efrul.ozersheli.executors

import android.app.Application
import android.app.NotificationManager
import android.content.ClipboardManager
import android.provider.Settings
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.automations.AutomationNotifications
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.platform.BatteryStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDateTime

/** The small actions of a step: what they leave on the phone, and what puts it back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PhoneActionsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val now = BuiltinContext(LocalDateTime.of(2026, 12, 27, 22, 0))
    private val resolver = app.contentResolver

    @Test
    fun `a notification needs the permission, and says the text`() = runTest {
        val manager = app.getSystemService(NotificationManager::class.java)
        val text = mapOf("text" to "לחבר מטען")
        val denied = NotifyShow(app).invoke(text, now)
        assertEquals("permission android.permission.POST_NOTIFICATIONS", denied.error)

        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        AutomationNotifications.createChannel(app)
        val shown = NotifyShow(app).invoke(text, now)
        assertTrue(shown.error, shown.ok)
        val notification = shadowOf(manager).allNotifications.single()
        assertEquals("לחבר מטען", notification.extras.getString("android.title"))
        assertEquals(AutomationNotifications.MESSAGES, notification.channelId)
        shown.undo!!.invoke()
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }

    @Test
    fun `the clipboard gets the text`() = runTest {
        assertTrue(ClipboardCopy(app).invoke(mapOf("text" to "הרצל 5"), now).ok)
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        assertEquals("הרצל 5", clipboard.primaryClip!!.getItemAt(0).text)
    }

    @Test
    fun `the rotation is locked, and put back`() = runTest {
        fun turns() = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION)
        Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        assertEquals(NO_ACCESS, RotationSet(app) { false }.invoke(mapOf("state" to "off"), now).error)
        assertEquals(1, turns())
        val locked = RotationSet(app) { true }.invoke(mapOf("state" to "off"), now)
        assertEquals(0, turns())
        assertEquals(Restore("rotation.set", mapOf("state" to "on")), locked.restore)
        locked.undo!!.invoke()
        assertEquals(1, turns())
    }

    @Test
    fun `how long the screen stays on is kept within what a phone allows`() = runTest {
        fun timeout() = Settings.System.getInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT)
        Settings.System.putInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
        val ten = ScreenTimeout(app) { true }.invoke(mapOf("duration" to 600L), now)
        assertEquals(600_000, timeout())
        assertEquals("המסך ייכבה אחרי 10 דקות בלי נגיעה.", ten.data["text"])
        assertEquals(Restore("screen.timeout", mapOf("duration" to 60L)), ten.restore)
        ScreenTimeout(app) { true }.invoke(mapOf("duration" to 7200L), now)
        assertEquals(1_800_000, timeout())
        ten.undo!!.invoke()
        assertEquals(60_000, timeout())
    }

    @Test
    fun `the text grows by a step, up to the biggest, and undo puts it back`() = runTest {
        fun size() = Settings.System.getFloat(resolver, Settings.System.FONT_SCALE)
        Settings.System.putFloat(resolver, Settings.System.FONT_SCALE, 1f)
        suspend fun ask(change: String) = TextSize(app) { true }.invoke(mapOf("change" to change), now)
        assertEquals(NO_ACCESS, TextSize(app) { false }.invoke(mapOf("change" to "bigger"), now).error)
        assertEquals(1f, size())

        val bigger = ask("bigger")
        assertEquals("הגדלתי את הטקסט בטלפון ל-115%.", bigger.data["text"])
        assertEquals(1.15f, size())
        bigger.undo!!.invoke()
        assertEquals(1f, size())

        assertEquals("הקטנתי את הטקסט בטלפון ל-85%.", ask("smaller").data["text"])
        assertEquals("הטקסט כבר בגודל הכי קטן.", ask("smaller").data["text"])
        ask("normal")
        assertEquals(1f, size())
        Settings.System.putFloat(resolver, Settings.System.FONT_SCALE, 2f)
        assertEquals("הטקסט כבר בגודל הכי גדול.", ask("bigger").data["text"])
    }

    @Test
    fun `the screen turns and stays so, and undo lets it turn by itself again`() = runTest {
        fun auto() = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION)
        fun rotation() = Settings.System.getInt(resolver, Settings.System.USER_ROTATION)
        Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        Settings.System.putInt(resolver, Settings.System.USER_ROTATION, Surface.ROTATION_0)
        suspend fun turn(way: String?) = ScreenTurn(app, canWrite = { true }) { 0 }.invoke(mapOf("way" to way), now)
        assertEquals(NO_ACCESS, ScreenTurn(app, canWrite = { false }) { 0 }.invoke(emptyMap(), now).error)
        assertEquals(1, auto())

        // The screen is tall now, so without a way it turns wide.
        val turned = turn(null)
        assertEquals("wide", turned.data["way"])
        assertEquals(0 to Surface.ROTATION_90, auto() to rotation())
        turned.undo!!.invoke()
        assertEquals(1 to Surface.ROTATION_0, auto() to rotation())

        turn("tall")
        assertEquals("it is held tall", 0 to Surface.ROTATION_0, auto() to rotation())
    }

    @Test
    fun `the battery says how long is left, when it is known`() = runTest {
        suspend fun say(percent: Int, charging: Boolean, left: Duration?) =
            BatteryStatusBuiltin { BatteryStatus(percent, charging, left) }.invoke(emptyMap(), now).data["text"]
        assertEquals("הסוללה ב-40%.", say(40, false, null))
        assertEquals(
            "הסוללה ב-40%, בטעינה. היא תתמלא בעוד בערך 50 דקות.",
            say(40, true, Duration.ofMinutes(48)),
        )
        assertEquals(
            "הסוללה ב-80%. לפי השימוש עד עכשיו היא תספיק לעוד בערך 19 שעות.",
            say(80, false, Duration.ofMinutes(19 * 60 + 20)),
        )
        assertEquals("הסוללה ב-100%, בטעינה.", say(100, true, Duration.ZERO))
    }
}
