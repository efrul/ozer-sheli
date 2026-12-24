package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.executors.AppsOpen
import io.github.efrul.ozersheli.executors.PhoneDial
import io.github.efrul.ozersheli.executors.SettingsOpen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.time.LocalDateTime

/** Screens that open while nobody looks at the assistant (docs/platform/automation.md §6). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ScreensTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val screens = Screens(app)
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val route = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=haifa"))
    private val now = BuiltinContext(LocalDateTime.parse("2026-12-23T08:00"))

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Screens.createChannel(app)
        app.install(
            "com.maps",
            "מפות",
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("geo")
            },
            IntentFilter(Intent.ACTION_DIAL).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("tel")
            },
            IntentFilter(Settings.ACTION_VPN_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
    }

    @After
    fun tearDown() {
        ShadowSettings.setCanDrawOverlays(false)
        Dispatchers.resetMain()
    }

    private suspend fun <T> automation(block: suspend () -> T): T =
        withContext(Unattended("כשמתחברים לרכב")) { block() }

    private fun started(): Intent? = shadowOf(app).nextStartedActivity

    private fun waiting(): List<Notification> = shadowOf(manager).allNotifications

    private fun Notification.title() = extras.getString(Notification.EXTRA_TITLE)

    @Test
    fun `a request opens its screen`() = runTest {
        assertEquals(Screens.Opened.NOW, screens.open(route))
        assertEquals(route.data, started()?.data)
        assertTrue(waiting().isEmpty())
    }

    @Test
    fun `an automation leaves the screen in a notification, and a tap opens it`() = runTest {
        assertEquals(Screens.Opened.BY_TAP, automation { screens.open(route) })
        assertNull("Android would drop it without a word", started())
        val notification = waiting().single()
        assertEquals("the app's own name", "מפות", notification.title())
        assertEquals("נגיעה פותחת · כשמתחברים לרכב", notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(Screens.CHANNEL, notification.channelId)

        notification.contentIntent.send()
        assertEquals(route.data, started()?.data)

        // The same screen again takes the place of the one that waits; another waits beside it.
        automation { screens.open(route) }
        assertEquals(1, waiting().size)
        automation { screens.open(route, "הדרך הביתה") }
        assertEquals(setOf("מפות", "הדרך הביתה"), waiting().map { it.title() }.toSet())
    }

    @Test
    fun `an automation opens the screen itself while the assistant is seen, or may show over other apps`() = runTest {
        screens.follow(app)
        val ours = Robolectric.buildActivity(Activity::class.java).setup()
        assertEquals(Screens.Opened.NOW, automation { screens.open(route) })
        ours.pause().stop()
        assertEquals(Screens.Opened.BY_TAP, automation { screens.open(route) })
        ShadowSettings.setCanDrawOverlays(true)
        assertTrue(screens.always())
        assertEquals(Screens.Opened.NOW, automation { screens.open(route) })
    }

    @Test
    @Config(sdk = [28])
    fun `before Android 10 every screen opens`() = runTest {
        assertTrue(screens.always())
        assertEquals(Screens.Opened.NOW, automation { screens.open(route) })
        assertEquals(route.data, started()?.data)
    }

    @Test
    fun `without notifications the step fails, and names what is missing`() = runTest {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(Screens.Opened.NO, automation { screens.open(route) })
        val opened = automation { SettingsOpen(app, screens).invoke(mapOf("panel" to "vpn"), now) }
        assertEquals(Manifest.permission.POST_NOTIFICATIONS, MissingAccess.permission(opened.error))
    }

    @Test
    fun `a screen that no app has is not left waiting`() = runTest {
        val nothing = runCatching { automation { screens.open(Intent("com.example.NOTHING")) } }
        assertTrue(nothing.exceptionOrNull() is ActivityNotFoundException)
        assertTrue(waiting().isEmpty())
    }

    @Test
    fun `the settings, an app, a call and an intent of a pack all wait by their own names`() = runTest {
        val apps = AppIndex(app).apply { all(refresh = true) }
        val opened = automation {
            listOf(
                SettingsOpen(app, screens).invoke(mapOf("panel" to "vpn"), now),
                AppsOpen(app, apps, screens).invoke(mapOf("app" to "מפות"), now),
                PhoneDial(app, screens).invoke(mapOf("number" to "0501234567", "name" to "אמא"), now),
            )
        }
        assertEquals(listOf(true, true, true), opened.map { it.ok && it.waiting })
        assertEquals(setOf("הגדרות: VPN", "מפות", "חיוג לאמא"), waiting().map { it.title() }.toSet())
        val intent = ResolvedIntent(action = Intent.ACTION_VIEW, data = "geo:0,0?q=akko")
        assertEquals(LaunchResult.Waiting, automation { AndroidIntentLauncher(app, screens).launch(intent) })
        assertEquals(LaunchResult.Launched, AndroidIntentLauncher(app, screens).launch(intent))
    }
}
