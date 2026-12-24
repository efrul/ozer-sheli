package io.github.efrul.ozersheli.executors

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.ToolInvoker
import io.github.efrul.ozersheli.platform.IntentText
import io.github.efrul.ozersheli.platform.install
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `intent.send`: a shortcut or a screen of another app, or an intent written by hand. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class IntentSendTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-23T10:00"))
    private val send = IntentSend(app)
    private val chat = Intent(Intent.ACTION_VIEW, Uri.parse("chat:mom"))
        .setPackage("com.chat")
        .putExtra("name", "אמא")
        .putExtra("unread", 3)
        .putExtra("loud", true)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app.install(
            "com.chat",
            "צ׳אטים",
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("chat")
            },
        )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun send(uri: String, vararg args: Pair<String, Any?>, dryRun: Boolean = false): BuiltinResult =
        send.invoke(mapOf("uri" to uri, *args), context.copy(dryRun = dryRun))

    @Test
    fun `an intent comes back from its text as it was, and a link is what opens it`() {
        val read = IntentText.read(IntentText.of(chat))!!
        assertTrue(read.filterEquals(chat))
        assertEquals("אמא", read.getStringExtra("name"))
        assertEquals(3, read.getIntExtra("unread", 0))
        assertTrue(read.getBooleanExtra("loud", false))

        val link = IntentText.read(" https://example.com/a?b=c ")!!
        assertEquals(Intent.ACTION_VIEW, link.action)
        assertEquals("https://example.com/a?b=c", link.dataString)
        assertNull(IntentText.read(" "))
        assertNull(IntentText.read("intent:#Intent;broken"))
    }

    @Test
    fun `what an intent may not do for whoever wrote it is taken away`() {
        val text = Intent(Intent.ACTION_VIEW, Uri.parse("content://ours/file"))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .apply { selector = Intent("elsewhere").setPackage("com.other") }
        val read = IntentText.read(IntentText.of(text))!!
        assertNull(read.selector)
        assertEquals(0, read.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TASK, read.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    @Test
    fun `a screen opens, and is told by the name it was given`() = runTest {
        val result = send(IntentText.of(chat), "label" to "צ׳אט עם אמא")
        assertTrue(result.ok)
        assertEquals("פתחתי: צ׳אט עם אמא.", result.data["text"])
        val opened = shadowOf(app).nextStartedActivity
        assertEquals("chat:mom", opened.dataString)
        assertEquals("אמא", opened.getStringExtra("name"))

        assertEquals("its own name otherwise", "פתחתי: צ׳אטים.", send(IntentText.of(chat)).data["text"])
    }

    @Test
    fun `a broadcast and a service go out as such`() = runTest {
        val refresh = Intent("com.chat.REFRESH").setPackage("com.chat")
        val sent = send(IntentText.of(refresh), "how" to "broadcast", "label" to "רענון")
        assertEquals("שלחתי שידור: רענון.", sent.data["text"])
        assertEquals("com.chat.REFRESH", shadowOf(app).broadcastIntents.last().action)

        val sync = Intent("com.chat.SYNC").setComponent(ComponentName("com.chat", "com.chat.Sync"))
        assertEquals("הפעלתי שירות: com.chat.SYNC.", send(IntentText.of(sync), "how" to "service").data["text"])
        assertEquals("com.chat.SYNC", shadowOf(app).nextStartedService.action)
    }

    @Test
    fun `an app that is gone is told as one, and nothing is sent to check`() = runTest {
        val gone = IntentText.of(Intent(Intent.ACTION_MAIN).setComponent(ComponentName("com.gone", "com.gone.Main")))
        shadowOf(app).checkActivities(true)
        assertEquals(ToolInvoker.NO_HANDLER, send(gone).error)
        assertFalse(send("intent:#Intent;broken").ok)
        assertFalse(send(IntentText.of(chat), "how" to "elsewhere").ok)

        assertTrue(send(IntentText.of(chat), dryRun = true).ok)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `a part of the assistant that is not for other apps stays closed`() = runTest {
        val inside = ComponentName(app, "io.github.efrul.ozersheli.Inside")
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = inside.packageName
                name = inside.className
                applicationInfo = ApplicationInfo(app.applicationInfo)
                exported = false
            },
        )
        assertFalse(send(IntentText.of(Intent().setComponent(inside))).ok)
        assertNull(shadowOf(app).nextStartedActivity)
        val ours = IntentText.of(Intent("anything").setPackage(app.packageName))
        assertFalse(send(ours, "how" to "broadcast").ok)
        assertFalse(send(ours, "how" to "service").ok)
        assertTrue(shadowOf(app).broadcastIntents.isEmpty())
    }
}
