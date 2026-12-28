package io.github.efrul.ozersheli.calls

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.alerts.Alerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "מציאת הטלפון": the third call of one number in five minutes rings loud on a quiet phone. Numbers are made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class FindPhoneTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val audio = app.getSystemService(AudioManager::class.java)
    private val shown = app.getSystemService(NotificationManager::class.java)
    private val find = FindPhone(app)
    private val minute = 60_000L
    private val start = 1_000_000_000L

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.createChannels(app)
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
    }

    private fun rings(vararg calls: Pair<String, Long>): List<Boolean> =
        calls.map { (number, at) -> find.ringing(number, start + at).also { find.stop() } }

    @Test
    fun `the third call in five minutes rings loud, and stops with the call`() {
        assertFalse(find.ringing("0521112222", start))
        find.stop()
        assertFalse(find.ringing("0521112222", start + minute))
        find.stop()
        assertEquals(0, shown.activeNotifications.size)

        assertTrue(find.ringing("0521112222", start + 2 * minute))
        val notification = shown.activeNotifications.single().notification
        assertEquals(Alerts.CHANNEL_RING, notification.channelId)
        assertTrue(notification.flags and Notification.FLAG_INSISTENT != 0)
        assertEquals(
            audio.getStreamMaxVolume(AudioManager.STREAM_ALARM),
            audio.getStreamVolume(AudioManager.STREAM_ALARM),
        )

        find.stop()
        assertEquals(0, shown.activeNotifications.size)
        assertEquals("the alarm is as loud as it was", 2, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals("the phone stays silent", AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
    }

    @Test
    fun `calls of others, far apart, or told twice are not counted`() {
        val a = "0521112222"
        assertEquals(List(4) { false }, rings(a to 0, a to minute, "035553333" to 2 * minute, a to 3 * minute))
        assertEquals(List(3) { false }, rings(a to 20 * minute, a to 24 * minute, a to 28 * minute))
        assertEquals(List(3) { false }, rings(a to 60 * minute, a to 61 * minute, a to 61 * minute + 500))
    }

    @Test
    fun `a phone that rings well by itself is left to`() {
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        audio.setStreamVolume(AudioManager.STREAM_RING, audio.getStreamMaxVolume(AudioManager.STREAM_RING), 0)
        val a = "0521112222"
        assertEquals(List(3) { false }, rings(a to 0, a to minute, a to 2 * minute))
        audio.setStreamVolume(AudioManager.STREAM_RING, 1, 0)
        assertEquals("turned low", listOf(true), rings(a to 3 * minute))
        audio.mode = AudioManager.MODE_IN_CALL
        assertEquals("in a call", listOf(false), rings(a to 4 * minute))
    }

    @Test
    fun `the phone tells of calls only with who calls, and answering stops the ring`() {
        val receiver = PhoneCallReceiver()
        fun state(state: String, number: String? = null) = receiver.onReceive(
            app,
            Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED).putExtra(TelephonyManager.EXTRA_STATE, state)
                .apply { number?.let { putExtra(TelephonyManager.EXTRA_INCOMING_NUMBER, it) } },
        )
        val now = System.currentTimeMillis()
        rings("0521112222" to now - start - 2 * minute, "0521112222" to now - start - minute)
        state(TelephonyManager.EXTRA_STATE_RINGING)
        assertEquals("a withheld number", 0, shown.activeNotifications.size)
        state(TelephonyManager.EXTRA_STATE_RINGING, "0521112222")
        assertEquals(1, shown.activeNotifications.size)
        state(TelephonyManager.EXTRA_STATE_OFFHOOK)
        assertEquals(0, shown.activeNotifications.size)
    }
}
