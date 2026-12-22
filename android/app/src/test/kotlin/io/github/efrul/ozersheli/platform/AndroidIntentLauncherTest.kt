package io.github.efrul.ozersheli.platform

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.ExtraValue
import io.github.efrul.ozersheli.engine.IntentTarget
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.ResolvedIntent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AndroidIntentLauncherTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `builds an activity intent with data, extras and flags`() {
        val intent = AndroidIntentLauncher.toAndroidIntent(
            ResolvedIntent(
                action = "android.intent.action.SET_ALARM",
                packageName = "com.google.android.deskclock",
                categories = listOf(Intent.CATEGORY_DEFAULT),
                extras = mapOf(
                    "android.intent.extra.alarm.HOUR" to ExtraValue.IntV(7),
                    "android.intent.extra.alarm.MESSAGE" to ExtraValue.Str("השכמה"),
                    "android.intent.extra.alarm.SKIP_UI" to ExtraValue.Bool(true),
                    "android.intent.extra.alarm.DAYS" to ExtraValue.IntList(listOf(1, 2, 3)),
                ),
                flags = listOf("CLEAR_TOP"),
            ),
        )
        assertEquals("android.intent.action.SET_ALARM", intent.action)
        assertEquals("com.google.android.deskclock", intent.`package`)
        assertTrue(intent.hasCategory(Intent.CATEGORY_DEFAULT))
        assertEquals(7, intent.getIntExtra("android.intent.extra.alarm.HOUR", 0))
        assertEquals("השכמה", intent.getStringExtra("android.intent.extra.alarm.MESSAGE"))
        assertTrue(intent.getBooleanExtra("android.intent.extra.alarm.SKIP_UI", false))
        assertEquals(arrayListOf(1, 2, 3), intent.getIntegerArrayListExtra("android.intent.extra.alarm.DAYS"))
        // Activities always start in a new task: the assistant window and services have none of their own.
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
    }

    @Test
    fun `sets data and type together, and leaves broadcasts without task flags`() {
        val intent = AndroidIntentLauncher.toAndroidIntent(
            ResolvedIntent(
                action = Intent.ACTION_VIEW,
                data = "geo:0,0?q=תל אביב",
                type = "text/plain",
                target = IntentTarget.BROADCAST,
            ),
        )
        assertEquals("geo:0,0?q=תל אביב", intent.dataString)
        assertEquals("text/plain", intent.type)
        assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun `an app installed beside the assistant opens its own screens`() {
        fun opens(app: String) = AndroidIntentLauncher.toAndroidIntent(
            ResolvedIntent(action = "io.github.efrul.ozersheli.action.OPEN_SKILLS", packageName = app),
            self = "io.github.efrul.ozersheli.beside",
        ).`package`
        assertEquals("io.github.efrul.ozersheli.beside", opens("io.github.efrul.ozersheli"))
        assertEquals("com.example.minyan", opens("com.example.minyan"))
    }

    @Test
    fun `a component reaches one screen, also by a class under the package`() {
        val intent = AndroidIntentLauncher.toAndroidIntent(
            ResolvedIntent(action = "com.example.minyan.action.NEXT", component = "com.example.minyan/.MainActivity"),
        )
        assertEquals("com.example.minyan", intent.component?.packageName)
        assertEquals("com.example.minyan.MainActivity", intent.component?.className)
        assertEquals("com.example.minyan.action.NEXT", intent.action)
        val full = AndroidIntentLauncher.toAndroidIntent(
            ResolvedIntent(action = Intent.ACTION_VIEW, component = "org.example.app/org.example.ui.Search"),
        )
        assertEquals("org.example.ui.Search", full.component?.className)
    }

    /** An app whose home screen has the filter that nearly every app has: MAIN and LAUNCHER, without DEFAULT. */
    private fun installApp(home: ComponentName) {
        val packages = shadowOf(app.packageManager)
        packages.addActivityIfNotPresent(home)
        packages.addIntentFilterForActivity(
            home,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
    }

    private fun openHome(packageName: String) = runBlocking {
        AndroidIntentLauncher(app).launch(
            ResolvedIntent(
                action = Intent.ACTION_MAIN,
                packageName = packageName,
                categories = listOf(Intent.CATEGORY_LAUNCHER),
            ),
        )
    }

    @Test
    fun `opens the home screen of an app by its package`() {
        val home = ComponentName("com.example.bus", "com.example.bus.Home")
        installApp(home)
        assertEquals(LaunchResult.Launched, openHome("com.example.bus"))
        val started = shadowOf(app).nextStartedActivity
        // Android looks for a screen with DEFAULT, which this one lacks, unless the intent names it.
        assertEquals(home, started.component)
        assertTrue(started.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertEquals(LaunchResult.NoHandler, openHome("com.example.not.installed"))
    }

    @Test
    fun `refuses unknown flags`() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidIntentLauncher.toAndroidIntent(
                ResolvedIntent(action = Intent.ACTION_VIEW, flags = listOf("NOT_A_FLAG")),
            )
        }
    }
}
