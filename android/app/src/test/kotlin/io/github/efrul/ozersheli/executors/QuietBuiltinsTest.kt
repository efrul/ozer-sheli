package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.Unattended
import io.github.efrul.ozersheli.platform.install
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class QuietBuiltinsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val now = BuiltinContext(LocalDateTime.of(2026, 12, 17, 12, 0))
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)

    private fun startedActivity(): String? = shadowOf(app).nextStartedActivity?.action

    @Test
    fun `dnd without access opens the access screen and changes nothing`() = runTest {
        shadowOf(notifications).setNotificationPolicyAccessGranted(false)
        val result = DndSet(app).invoke(mapOf("state" to "on"), now)
        assertFalse(result.ok)
        assertEquals(NO_ACCESS, result.error)
        assertEquals(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, startedActivity())
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)
    }

    @Test
    fun `dnd on uses the priority rules, and undo lets everything through again`() = runTest {
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        val result = DndSet(app).invoke(mapOf("state" to "on"), now)
        assertTrue(result.ok)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.currentInterruptionFilter)
        checkNotNull(result.undo).invoke()
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)

        DndSet(app).invoke(mapOf("state" to "on"), now)
        assertEquals("off", DndSet(app).invoke(mapOf("state" to "toggle"), now).data["state"])
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)
    }

    @Test
    fun `vibrate needs no access, silent does`() = runTest {
        shadowOf(notifications).setNotificationPolicyAccessGranted(false)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL

        val vibrate = RingerSet(app).invoke(mapOf("mode" to "vibrate"), now)
        assertTrue(vibrate.ok)
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)
        checkNotNull(vibrate.undo).invoke()
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)

        val silent = RingerSet(app).invoke(mapOf("mode" to "silent"), now)
        assertEquals(NO_ACCESS, silent.error)
        assertEquals(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, startedActivity())
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)

        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        assertTrue(RingerSet(app).invoke(mapOf("mode" to "silent"), now).ok)
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
    }

    @Test
    fun `an end of an automation leaves what was changed by hand`() = runTest {
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        val silent = RingerSet(app).invoke(mapOf("mode" to "silent"), now)
        val back = checkNotNull(silent.restore)
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertTrue(RingerSet(app).invoke(back.args, now).ok)
        assertEquals("by hand", AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        assertTrue(RingerSet(app).invoke(back.args, now).ok)
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)

        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        val off = checkNotNull(DndSet(app).invoke(mapOf("state" to "on"), now).restore)
        DndSet(app).invoke(off.args, now)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)
    }

    @Test
    fun `brightness without permission opens the screen for it`() = runTest {
        val result = BrightnessSet(app, canWrite = { false }).invoke(mapOf("level" to 50), now)
        assertEquals(NO_ACCESS, result.error)
        assertNull("the pack's own words, that the screen was opened", result.say)
        assertEquals(Settings.ACTION_MANAGE_WRITE_SETTINGS, startedActivity())
    }

    /** Android drops a screen that an automation opens, without a word: nobody is told that it was opened. */
    @Test
    fun `an automation leaves the access screen in a notification, and says so`() = runTest {
        app.install(
            "com.android.settings",
            "שינוי הגדרות המערכת",
            IntentFilter(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("package")
            },
        )
        Screens.createChannel(app)
        val brightness = BrightnessSet(app, canWrite = { false })
        suspend fun atNight() = withContext(Unattended("כל לילה")) { brightness.invoke(mapOf("level" to 5), now) }

        val silent = atNight()
        assertEquals(NO_ACCESS, silent.error)
        assertEquals("with no notifications", "חסר לי אישור לשנות את הגדרות המערכת.", silent.say)

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(
            "חסר לי אישור לשנות את הגדרות המערכת. הכנתי התראה: נגיעה בה פותחת את המסך שבו מאשרים.",
            atNight().say,
        )
        assertNull(startedActivity())
        shadowOf(notifications).allNotifications.single().contentIntent.send()
        assertEquals(Settings.ACTION_MANAGE_WRITE_SETTINGS, startedActivity())
    }

    @Test
    fun `brightness puts the slider where it was asked, turns adaptive off, and undo restores both`() = runTest {
        val resolver = app.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 200)
        Settings.System.putInt(
            resolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
        )
        val brightness = BrightnessSet(app, canWrite = { true })

        val half = brightness.invoke(mapOf("level" to 50), now)
        assertTrue(half.ok)
        // The middle of the slider is 1/12 of the range on the gamma curve, not half of it.
        assertEquals(22, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE),
        )
        checkNotNull(half.undo).invoke()
        assertEquals(200, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
            Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE),
        )

        // As a value, for the end of an automation: adaptive again, or the place it was at.
        assertEquals(mapOf("direction" to "auto"), half.restore?.args)
        assertEquals(
            mapOf("level" to 50),
            brightness.invoke(mapOf("level" to 50), now).let {
                brightness.invoke(mapOf("direction" to "up"), now).restore?.args
            },
        )

        brightness.invoke(mapOf("level" to 50), now)
        val some = BuiltinContext(now.now, dryRun = true)
        assertEquals(80, brightness.invoke(mapOf("direction" to "up", "steps" to "2"), some).data["level"])
        assertEquals(30, brightness.invoke(mapOf("direction" to "down", "by" to 20.0), some).data["level"])
        val up = brightness.invoke(mapOf("direction" to "up"), now)
        assertEquals(65, up.data["level"])
        assertEquals(mapOf("level" to 50), up.restore?.args)
        assertEquals(100, brightness.invoke(mapOf("level" to 100), now).data["level"])
        assertEquals(255, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(true, brightness.invoke(mapOf("direction" to "auto"), now).data["auto"])
    }

    @Test
    fun `the brightness curve and its inverse agree`() {
        for (percent in 0..100) {
            val position = percent / 100.0
            assertTrue(abs(BrightnessCurve.positionOf(BrightnessCurve.levelOf(position)) - position) < 1e-6)
        }
        assertEquals(1.0 / 12, BrightnessCurve.levelOf(0.5), 1e-9)
        assertEquals(1.0, BrightnessCurve.levelOf(1.0), 1e-3)
    }
}
