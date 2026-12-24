package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.assist.AssistActivity
import io.github.efrul.ozersheli.surfaces.AssistantShortcutActivity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What an app opens for others: its shortcuts, those it makes of a choice, and its screens. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AppOffersTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val offers = AppOffers(app)

    /** This app, which declares some of each. */
    private val ours = AppEntry(app.packageName, MainActivity::class.java.name, "עוזר שלי", emptyList())

    @Test
    fun `the fixed shortcuts of an app come with their intents`() = runTest {
        val shortcuts = offers.of(ours).shortcuts
        assertEquals(listOf("דיבור לעוזר", "הקלדה לעוזר", "פתק חדש", "תזכורת חדשה"), shortcuts.map { it.label })
        val listen = IntentText.read(shortcuts.first().intent)!!
        assertEquals(ComponentName(app, AssistActivity::class.java), listen.component)
        assertEquals("listen", listen.getStringExtra("io.github.efrul.ozersheli.extra.MODE"))
        assertTrue(shortcuts.all { it.icon != 0 })
        assertNotNull(offers.icon(ours, shortcuts.first(), size = 48))
    }

    @Test
    fun `an app makes a shortcut of what is chosen in it`() = runTest {
        val makers = offers.of(ours).makers
        assertTrue(makers.size > 20)
        val note = makers.single { it.label == "פתק חדש" }
        val screen = Robolectric.buildActivity(AssistantShortcutActivity::class.java, note.intent).setup().get()
        val made = offers.made(shadowOf(screen).resultIntent)!!
        assertEquals("פתק חדש", made.label)
        assertNotNull(IntentText.read(made.intent))

        assertNull("only the launcher may open it", offers.made(Intent().putExtra("other", 1)))
        assertNull("the choice was cancelled", offers.made(null))
    }

    @Test
    fun `a shortcut to a screen that is not for other apps is not offered`() = runTest {
        val info = ApplicationInfo().apply { packageName = "com.chat" }
        fun screen(name: String, label: String? = null, open: Boolean = true, needs: String? = null) =
            ActivityInfo().apply {
                packageName = "com.chat"
                this.name = "com.chat.$name"
                applicationInfo = info
                nonLocalizedLabel = label
                exported = open
                permission = needs
            }
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "com.chat"
                applicationInfo = info
                activities = arrayOf(
                    screen("Main", "צ׳אטים"),
                    screen("ComposeMailActivity"),
                    screen("QRScanner", "סריקת קוד"),
                    screen("Inside", open = false),
                    screen("Guarded", needs = Manifest.permission.CALL_PHONE),
                )
            },
        )
        val chat = AppEntry("com.chat", "com.chat.Main", "צ׳אטים", emptyList())
        val screens = offers.of(chat).screens
        assertEquals(listOf("סריקת קוד", "Compose Mail"), screens.map { it.label })
        assertEquals(listOf("QRScanner", null), screens.map { it.detail })
        assertEquals("com.chat.QRScanner", IntentText.read(screens.first().intent)!!.component!!.className)

        shadowOf(app).grantPermissions(Manifest.permission.CALL_PHONE)
        assertTrue("Guarded" in offers.of(chat).screens.map { it.label })
    }

    @Test
    fun `an app that is gone has nothing, and an answer to a screen that is closed is not taken`() = runTest {
        assertEquals(Offered(), offers.of(AppEntry("com.gone", "com.gone.Main", "איננה", emptyList())))
        val nowhere = Intent(Intent.ACTION_VIEW, Uri.parse("nowhere:1"))

        @Suppress("DEPRECATION")
        val answer = Intent().putExtra(Intent.EXTRA_SHORTCUT_INTENT, nowhere)
        assertNull(offers.made(answer))
        app.install(
            "com.maps",
            "מפות",
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("nowhere")
            },
        )
        assertEquals("", offers.made(answer)!!.label)
    }

    @Test
    fun `the name of a class is read as words`() {
        assertEquals("Compose Mail", AppOffers.words("ComposeMailActivity"))
        assertEquals("QR Scanner", AppOffers.words("QRScannerActivity"))
        assertEquals("Main 2", AppOffers.words("Main_2"))
        assertEquals("Activity", AppOffers.words("Activity"))
    }
}
