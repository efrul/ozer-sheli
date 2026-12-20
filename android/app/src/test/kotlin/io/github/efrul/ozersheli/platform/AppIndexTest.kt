package io.github.efrul.ozersheli.platform

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The names [AppIndex] gives the recognizer: a request that is only one of them opens the app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AppIndexTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    // Loading on the caller's thread keeps the test deterministic.
    private val index = AppIndex(app, io = Dispatchers.Unconfined)

    private fun install(pkg: String, label: String) {
        val pm = shadowOf(app.packageManager)
        pm.installPackage(
            PackageInfo().apply {
                packageName = pkg
                applicationInfo = ApplicationInfo().apply {
                    packageName = pkg
                    nonLocalizedLabel = label
                }
            },
        )
        val activity = ComponentName(pkg, "$pkg.Main")
        pm.addActivityIfNotPresent(activity)
        val launcher = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        pm.addIntentFilterForActivity(activity, launcher)
    }

    private fun knows(vararg words: String): Boolean = index.installedApps().distance(words.toList()) == 0.0

    @Test
    fun `the recognizer knows the installed apps by their labels and Hebrew names`() {
        assertTrue("nothing before the index loads", index.installedApps().isEmpty)
        install("com.whatsapp", "WhatsApp")
        install("com.google.android.calculator", "Calculator")
        runBlocking { index.all() }
        assertTrue(knows("whatsapp"))
        assertTrue(knows("וואטסאפ"))
        // From the APK's apps.yaml, beside the index's own aliases.
        assertTrue(knows("וואטסאפ", "ביזנס"))
        assertTrue(knows("מחשבון"))
        assertTrue(knows("calculator"))
        assertNull("Waze is not installed", index.installedApps().distance(listOf("וייז")))
        val calculator = runBlocking { index.all() }.first { it.packageName == "com.google.android.calculator" }
        assertTrue(calculator.aliases.contains("המחשבון"))
    }

    @Test
    fun `installing an app makes its name known to the next request`() {
        install("com.whatsapp", "WhatsApp")
        index.start(CoroutineScope(Dispatchers.Unconfined))
        assertTrue(knows("וואטסאפ"))
        val before = index.installedApps()
        assertNull(before.distance(listOf("וייז")))

        install("com.waze", "Waze")
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.fromParts("package", "com.waze", null)))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(knows("וייז"))
        assertTrue(knows("waze"))
        assertEquals(0.0, index.installedApps().distance(listOf("וואטסאפ")))
    }
}
