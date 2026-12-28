package io.github.efrul.ozersheli.automations

import android.app.Application
import android.app.Notification
import android.content.Context
import android.os.Process
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.PhoneEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What a notification, a change of the phone's state and an app in front become as events of automations. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PeopleEventsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val events = NotificationEvents(own = "our.app", label = { "App $it" })

    private fun posted(id: Int, packageName: String = "chat", build: NotificationCompat.Builder.() -> Unit) =
        @Suppress("DEPRECATION")
        StatusBarNotification(
            packageName,
            packageName,
            id,
            null,
            1,
            1,
            0,
            NotificationCompat.Builder(app, "c").setSmallIcon(android.R.drawable.ic_dialog_info).apply(build).build(),
            Process.myUserHandle(),
            1L,
        )

    private fun chat(vararg messages: Pair<String?, String>, group: String? = null) =
        NotificationCompat.MessagingStyle(Person.Builder().setName("אני").build()).also { style ->
            messages.forEachIndexed { i, (from, text) ->
                style.addMessage(text, i.toLong(), from?.let { Person.Builder().setName(it).build() })
            }
            if (group != null) style.setConversationTitle(group).setGroupConversation(true)
        }

    @Test
    fun `the last message of a conversation, with who wrote it and where`() {
        val event = events.event(posted(1) { setStyle(chat("אבא" to "שלום", "אמא" to "אני בדרך", group = "המשפחה")) })
        assertEquals("אמא", event?.get("from"))
        assertEquals("אני בדרך", event?.get("message"))
        assertEquals("המשפחה", event?.get("chat"))
        assertEquals(PhoneEvents.MESSAGE, event?.get("kind"))
        assertEquals("App chat", event?.get("label"))
    }

    @Test
    fun `the same words again, one's own answer and what was there before are no event`() {
        val first = posted(1) { setStyle(chat("אמא" to "אני בדרך")) }
        events.before(listOf(first))
        assertNull(events.event(first))
        assertNull(events.event(posted(1) { setStyle(chat("אמא" to "אני בדרך", null to "מעולה")) }))
        val next = posted(1) { setStyle(chat("אמא" to "אני בדרך", null to "מעולה", "אמא" to "הגעתי")) }
        assertEquals("הגעתי", events.event(next)?.get("message"))
    }

    @Test
    fun `a chat that goes on is remembered, however many others come`() {
        val mine = posted(1_000) { setStyle(chat("אמא" to "אני בדרך")) }
        fun others(ids: IntRange) = ids.forEach { events.event(posted(it) { setContentTitle("אחר") }) }
        assertNotNull(events.event(mine))
        others(1..199)
        assertNull(events.event(mine))
        others(200..201)
        assertNull(events.event(mine))
    }

    @Test
    fun `the same notice after it was dismissed is another event, and a message is not`() {
        fun motion() = posted(7, "door") { setContentTitle("דלת").setContentText("זוהתה תנועה") }
        assertNotNull(events.event(motion()))
        assertNull(events.event(motion()))
        events.gone(motion())
        assertNotNull(events.event(motion()))
        fun message() = posted(8) { setStyle(chat("אמא" to "אני בדרך")) }
        assertNotNull(events.event(message()))
        events.gone(message())
        assertNull(events.event(message()))
    }

    @Test
    fun `an app's notice is not a message, and what stays, sums up or is ours is nothing`() {
        val notice = events.event(posted(2, "bank") { setContentTitle("זיכוי").setContentText("נכנסו 100 שקל") })
        assertNull(notice?.get("kind"))
        assertEquals("bank", notice?.get("app"))
        assertNull(events.event(posted(3) { setContentTitle("נגן").setOngoing(true) }))
        assertNull(events.event(posted(4) { setContentTitle("5").setGroup("g").setGroupSummary(true) }))
        assertNull(events.event(posted(5, "our.app") { setContentTitle("שלנו") }))
        assertNull(events.event(posted(6) { setCategory(Notification.CATEGORY_MESSAGE) }))
    }

    @Test
    fun `a call rings, is answered and ends, or is missed`() {
        val calls = CallEventReceiver.Calls(app.getSharedPreferences("calls", Context.MODE_PRIVATE))
        val (ringing, offHook) = TelephonyManager.EXTRA_STATE_RINGING to TelephonyManager.EXTRA_STATE_OFFHOOK
        val idle = TelephonyManager.EXTRA_STATE_IDLE
        assertNull(calls.change(idle, null))
        assertEquals("ringing" to "050", calls.change(ringing, "050"))
        assertNull(calls.change(ringing, "050"))
        assertEquals("answered" to "050", calls.change(offHook, null))
        assertEquals("ended" to "050", calls.change(idle, null))
        assertEquals("ringing" to null, calls.change(ringing, null))
        assertEquals("missed" to null, calls.change(idle, null))
        assertEquals("outgoing" to "052", calls.change(offHook, "052"))
        assertEquals("ended" to "052", calls.change(idle, null))
    }

    @Test
    fun `a call that rings during another one is not known to be answered`() {
        val calls = CallEventReceiver.Calls(app.getSharedPreferences("waiting", Context.MODE_PRIVATE))
        val (ringing, offHook) = TelephonyManager.EXTRA_STATE_RINGING to TelephonyManager.EXTRA_STATE_OFFHOOK
        assertEquals("outgoing" to "052", calls.change(offHook, "052"))
        assertEquals("ringing" to "050", calls.change(ringing, "050"))
        assertNull(calls.change(offHook, "050"))
        assertEquals("ended" to "052", calls.change(TelephonyManager.EXTRA_STATE_IDLE, "052"))
        // The next one is by itself again.
        assertEquals("ringing" to "050", calls.change(ringing, "050"))
        assertEquals("answered" to "050", calls.change(offHook, "050"))
    }

    @Test
    fun `from Android 9 a change without its number is a copy, and before it a hidden caller`() {
        assertTrue(CallEventReceiver.repeats(numbered = false, readsLog = true, sdk = 28))
        assertFalse(CallEventReceiver.repeats(numbered = true, readsLog = true, sdk = 28))
        assertFalse(CallEventReceiver.repeats(numbered = false, readsLog = false, sdk = 28))
        assertFalse(CallEventReceiver.repeats(numbered = false, readsLog = true, sdk = 27))
    }

    @Test
    fun `an app is opened when it takes the place of another, and what comes over it for a moment is not`() {
        val front = AppInFront("our.app")
        assertEquals(emptyList<Any>(), front.changed("home"))
        val opened = front.changed("com.waze").map { it["app"] to it["state"] }
        assertEquals(listOf<Any>("home" to "closed", "com.waze" to "opened"), opened)
        assertEquals(emptyList<Any>(), front.changed("our.app"))
        assertEquals(emptyList<Any>(), front.changed("com.android.systemui"))
        assertEquals(emptyList<Any>(), front.changed("com.waze"))
    }
}
