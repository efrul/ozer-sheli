package io.github.efrul.ozersheli.automations

import android.app.Application
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.engine.Commands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class BackgroundListeningTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private val watching = MutableStateFlow(emptySet<String>())
    private val enabled = MutableStateFlow(true)
    private var assistant = false

    private val services = mutableListOf<ServiceController<ListeningService>>()

    @Before
    fun setUp() {
        ListeningService.wanted = null
        ListeningService.inForeground = false
    }

    @After
    fun tearDown() {
        scope.cancel()
        services.forEach { it.destroy() }
    }

    private fun start() =
        BackgroundListening(app, watching, enabled, isAssistant = { assistant }).also { it.start(scope) }

    /** The start of the service since the last call, or null when there was none. */
    private fun startIntent(): Intent? = shadowOf(app).nextStartedService
        ?.also { assertEquals(ListeningService::class.java.name, it.component?.className) }

    /** The watches the service was last started with, or null when it was not started since the last call. */
    private fun started(): List<String>? = startIntent()?.getStringArrayListExtra(ListeningService.EXTRA_WATCHES)

    private fun stopped(): Boolean = shadowOf(app).nextStoppedService
        ?.let { it.component?.className == ListeningService::class.java.name } ?: false

    /** Runs the service as Android does after a start: it is created and goes to the foreground. */
    private fun run(intent: Intent?): ListeningService =
        Robolectric.buildService(ListeningService::class.java, intent).create().startCommand(0, 1)
            .also { services += it }.get()

    @Test
    fun `only what a running process hears, with the setting on and without the assistant role`() {
        val all = setOf(DeviceEvents.BATTERY_LOW, DeviceEvents.POWER, DeviceEvents.BLUETOOTH, DeviceEvents.WIFI)
        val inProcess = setOf(DeviceEvents.BATTERY_LOW, DeviceEvents.POWER, DeviceEvents.WIFI)
        assertEquals(inProcess, BackgroundListening.wanted(all, enabled = true, assistant = false))
        assertEquals(emptySet<String>(), BackgroundListening.wanted(all, enabled = false, assistant = false))
        assertEquals(emptySet<String>(), BackgroundListening.wanted(all, enabled = true, assistant = true))
        assertEquals(
            "Bluetooth wakes the app by itself",
            emptySet<String>(),
            BackgroundListening.wanted(setOf(DeviceEvents.BLUETOOTH), enabled = true, assistant = false),
        )
        assertEquals(
            "a command waits for a request, and no event of the phone",
            emptySet<String>(),
            BackgroundListening.wanted(setOf(Commands.WATCH), enabled = true, assistant = false),
        )
    }

    @Test
    fun `the service runs while an automation waits, and stops when the setting is turned off`() {
        start()
        assertNull("nothing waits yet", started())
        assertFalse("and nothing runs", stopped())

        watching.value = setOf(DeviceEvents.WIFI, DeviceEvents.BATTERY_LOW)
        val intent = startIntent()!!
        assertEquals(
            listOf(DeviceEvents.BATTERY_LOW, DeviceEvents.WIFI),
            intent.getStringArrayListExtra(ListeningService.EXTRA_WATCHES),
        )
        run(intent)

        enabled.value = false
        assertTrue(stopped())
        assertNull(started())
    }

    @Test
    fun `becoming the default assistant stops it once the role is checked again`() {
        watching.value = setOf(DeviceEvents.HEADPHONES)
        val listening = start()
        val intent = startIntent()!!
        assertEquals(listOf(DeviceEvents.HEADPHONES), intent.getStringArrayListExtra(ListeningService.EXTRA_WATCHES))
        run(intent)

        assistant = true
        assertFalse("Android says nothing when the role moves", stopped())
        listening.refresh()
        assertTrue(stopped())

        assistant = false
        listening.refresh()
        assertEquals(listOf(DeviceEvents.HEADPHONES), started())
    }

    @Test
    fun `turned off on its way to the foreground, it gets there and then stops itself`() {
        watching.value = setOf(DeviceEvents.POWER)
        start()
        val intent = startIntent()!!

        enabled.value = false
        assertFalse("Android crashes the app when it is stopped before it reaches the foreground", stopped())

        val service = run(intent)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun `a plain start from the front, and a start for the foreground only from the background`() {
        val intent = ListeningService.intent(app, listOf(DeviceEvents.POWER))
        val front = Starts(app, inBackground = false)
        BackgroundListening.start(front, intent)
        assertEquals("no deadline to reach the foreground while the main thread is busy", listOf("plain"), front.calls)

        val background = Starts(app, inBackground = true)
        BackgroundListening.start(background, intent)
        assertEquals(listOf("plain", "foreground"), background.calls)

        val refused = Starts(app, inBackground = true, foregroundAllowed = false)
        BackgroundListening.start(refused, intent)
        assertEquals(
            "Android 12 and later refuse both from the background",
            listOf("plain", "foreground"),
            refused.calls,
        )
    }

    /** Records how the service was started, refusing what Android refuses an app in the background. */
    private class Starts(
        base: Context,
        private val inBackground: Boolean,
        private val foregroundAllowed: Boolean = true,
    ) : ContextWrapper(base) {
        val calls = mutableListOf<String>()

        override fun startService(service: Intent?): ComponentName? {
            calls += "plain"
            if (inBackground) throw IllegalStateException("Not allowed to start service: app is in background")
            return service?.component
        }

        override fun startForegroundService(service: Intent?): ComponentName? {
            calls += "foreground"
            if (!foregroundAllowed) throw IllegalStateException("startForegroundService() not allowed")
            return service?.component
        }
    }

    @Test
    fun `the service comes to the front with a notification of what it listens for`() {
        val service = run(ListeningService.intent(app, listOf(DeviceEvents.WIFI, DeviceEvents.BATTERY_LOW)))
        val notification = shadowOf(service).lastForegroundNotification
        assertEquals("סוללה · וויפי", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(ListeningService.CHANNEL, notification.channelId)
        assertFalse(shadowOf(service).isForegroundStopped)
        assertFalse(shadowOf(service).isStoppedBySelf)

        // Restarted by Android after the process was killed: no watches until the next start.
        val restarted = run(null)
        assertFalse("what it should listen for is not known yet", shadowOf(restarted).isStoppedBySelf)
        assertEquals(
            "אוטומציות שמחכות לאירוע בטלפון",
            shadowOf(restarted).lastForegroundNotification.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
    }
}
