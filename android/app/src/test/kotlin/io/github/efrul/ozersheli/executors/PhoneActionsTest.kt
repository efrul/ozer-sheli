package io.github.efrul.ozersheli.executors

import android.app.Application
import android.app.NotificationManager
import android.content.ClipboardManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.automations.AutomationNotifications
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.Restore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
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
}
