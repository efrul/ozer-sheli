package io.github.efrul.ozersheli.automations

import android.app.AppOpsManager
import android.app.Application
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.os.PowerManager
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.AlertNow
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.builtins.Read
import io.github.efrul.ozersheli.platform.ActiveNotification
import io.github.efrul.ozersheli.platform.NotificationSource
import io.github.efrul.ozersheli.platform.NowPlaying
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the conditions of now read from Android: the notifications, and the app that was opened last. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class AndroidPhoneScreenTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val usage = shadowOf(app.getSystemService(UsageStatsManager::class.java))
    private val now = 1_800_000_000_000L
    private var allowed = true
    private var active: List<ActiveNotification>? = emptyList()

    private val source = object : NotificationSource {
        override fun allowed() = allowed

        override fun active() = active

        override fun reply(key: String, text: String) = false

        override fun players(): List<NowPlaying>? = null

        override fun control(packageName: String, command: String) = false
    }

    private val screen = AndroidPhoneScreen(app, source) { now }

    private fun usageAccess(mode: Int) = shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        app.packageName,
        mode,
    )

    private fun opened(name: String, minutesAgo: Int) =
        usage.addEvent(name, now - minutesAgo * 60_000L, UsageEvents.Event.ACTIVITY_RESUMED)

    @Test
    fun theAppUnderTheAssistantIsTheOneOnTheScreen() = runBlocking {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        usageAccess(AppOpsManager.MODE_ERRORED)
        assertEquals(Read.Denied(PhoneEvents.USAGE_ACCESS), screen.app())
        usageAccess(AppOpsManager.MODE_ALLOWED)
        assertEquals(Read.Value(null), screen.app())
        opened("com.film", minutesAgo = 150)
        assertEquals("opened hours ago, and still there", Read.Value("com.film"), screen.app())
        opened("com.waze", minutesAgo = 3)
        opened(app.packageName, minutesAgo = 1)
        opened("com.android.systemui", minutesAgo = 1)
        assertEquals(Read.Value("com.waze"), screen.app())
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        assertEquals("the screen is off", Read.Value(null), screen.app())
    }

    @Test
    fun theNotificationsNeedAnAccess() = runBlocking {
        active = listOf(ActiveNotification("k", "com.whatsapp", "וואטסאפ", "אמא", "אני בדרך", now, canReply = true))
        assertEquals(Read.Value(listOf(AlertNow("com.whatsapp", "אמא", "אני בדרך"))), screen.alerts())
        active = null
        assertTrue("not bound yet", screen.alerts() is Read.Unknown)
        allowed = false
        assertEquals(Read.Denied(PhoneEvents.NOTIFICATION_ACCESS), screen.alerts())
    }
}
