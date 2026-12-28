package io.github.efrul.ozersheli.platform

import android.app.Application
import android.app.KeyguardManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.assist.toResultUi
import io.github.efrul.ozersheli.builtins.BuiltinCatalog
import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.PrivacyGate
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.packs.PackStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What the assistant does over the lock screen (docs/platform/assistant.md §3.1), with the packs of the APK. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LockedPhoneTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val factory by lazy { EngineFactory(app.assets, PackStore(File(folder.root, "imported"))) }
    private val ran = mutableListOf<String>()

    /** "בקשות פרטיות בטלפון נעול" in the settings. */
    private var privateToo = false

    /** What waits for the phone to be unlocked. */
    private val waiting = listOf(
        "מה התזכורות שלי",
        "מה ברשימת הקניות",
        "מה יש לי מחר ביומן",
        "מי התקשר אליי",
        "מה המספר של אמא",
        "מי זה אלון",
        "מה ההתראות שלי",
        "מה כתבתי על הביטוח",
        "תשלח לאמא SMS אני בדרך",
        // It does whatever the user built it to.
        "תפעיל את המאקרו שינה",
        // Not asked "איזה פתק למחוק?" first, only to hear after the answer that the phone is locked.
        "תמחק פתק",
        // Tools of the packs, by what they do inside: they read the reminders, a place that was saved as a note, or the
        // screen, and send an SMS.
        "בוקר טוב",
        "איפה חניתי",
        "איפה המקום ששמרתי בשם הבריכה",
        "תתקשר למספר שעל המסך",
        "תתרגם את המסך",
        "תשלח לאמא את המיקום שלי",
        // Saved, they would go on doing it on a locked phone.
        "כל יום בשבע בבוקר תשלח לאמא SMS אני בדרך",
        "כל יום בשבע בבוקר תקריא לי את התזכורות",
    )

    /** Every platform builtin, answering that it found something. */
    private val builtins = PureBuiltins.catalog.keys.map { name ->
        object : Builtin {
            override val id = name

            override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
                ran += name
                val here = mapOf("lat" to 31.77, "lon" to 35.21)
                return BuiltinResult(
                    data = mapOf("found" to true, "phone" to "0501234567", "text" to "הנה") + here + args,
                )
            }
        }
    }

    private val launcher = object : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult {
            ran += intent.data ?: intent.action
            return LaunchResult.Launched
        }
    }

    private val engine by lazy {
        factory.create(
            builtins,
            launcher,
            AllCapabilities,
            Clock.fixed(Instant.parse("2026-12-16T06:00:00Z"), ZoneId.of("Asia/Jerusalem")),
            privacy = LockedPhone(app) { privateToo },
        )
    }

    private suspend fun ask(text: String) = engine.handle(Request(text, now = LocalDateTime.of(2026, 12, 16, 8, 0)))

    @Test
    fun `a request that shows what is saved on the phone asks to unlock it first`() = runTest {
        keyguard.setIsDeviceLocked(true)
        for (text in waiting) {
            val held = ask(text)
            assertEquals("$text: $held", PrivacyGate.LOCKED, (held as? Response.Failed)?.reason)
            assertEquals(text, listOf(ResultAction.UNLOCK), held.toResultUi("אחר").actions)
        }
        assertEquals("nothing was read or started", emptyList<String>(), ran)

        // Unlocked, the same request is answered.
        keyguard.setIsDeviceLocked(false)
        assertTrue(ask("מה התזכורות שלי") is Response.Done)
    }

    @Test
    fun `with the switch in the settings on, nothing waits for the phone to be unlocked`() = runTest {
        keyguard.setIsDeviceLocked(true)
        privateToo = true
        for (text in waiting) {
            val answer = ask(text)
            assertNotEquals("$text: $answer", PrivacyGate.LOCKED, (answer as? Response.Failed)?.reason)
            // The next request is not an answer to what this one asked.
            ask("ביטול")
        }
        assertTrue("$ran", ran.containsAll(listOf("reminders.list", "lists.show", "notes.search", "screen.read")))

        // Turned off, the next request waits again.
        privateToo = false
        assertEquals(PrivacyGate.LOCKED, (ask("מה התזכורות שלי") as? Response.Failed)?.reason)
    }

    @Test
    fun `the rest works over the lock screen`() = runTest {
        keyguard.setIsDeviceLocked(true)
        val open = listOf(
            "מה השעה",
            "תדליק את הפנס",
            "תרשום פתק לקנות חלב",
            "תזכיר לי מחר בשמונה לקנות חלב",
            "תוסיף חלב לרשימת הקניות",
            "תתקשר לאמא",
            "איפה אני",
            // Written down there, and shown only on an unlocked phone.
            "תזכור איפה חניתי",
            "תקבע לי פגישה עם רונית מחר בעשר",
        )
        for (text in open) {
            val answer = ask(text)
            assertTrue("$text: $answer", answer is Response.Done)
        }
    }

    @Test
    fun `it is closed only while the phone asks for its lock, and the switch is off`() = runTest {
        val phone = LockedPhone(app) { privateToo }
        keyguard.setIsDeviceLocked(true)
        assertTrue(phone.isClosed())
        privateToo = true
        assertFalse(phone.isClosed())
        assertTrue("the phone itself is locked all the same", phone.isLocked())
        privateToo = false
        // The lock screen of a phone without a PIN, or at a trusted place, is only a picture.
        keyguard.setIsDeviceLocked(false)
        keyguard.setKeyguardLocked(true)
        assertFalse(phone.isClosed())
    }

    @Test
    fun `every builtin of the phone is either private or known to be fine over the lock screen`() {
        // A new one fails here until it is decided: into LockedPhone.PRIVATE, when its answer shows what the user wrote or
        // received, or it sends something in their name; otherwise into this list.
        val open = setOf(
            "notes.create", "notes.open", "reminders.create", "reminder.notify",
            "lists.add", "lists.remove", "lists.create", "lists.clear_done", "lists.move", "events.add",
            "assistant.undo", "assistant.repeat", "assistant.help",
            "torch.set", "volume.set", "volume.adjust", "volume.sound", "ringer.set", "dnd.set", "brightness.set",
            "device.toggle", "change.hold", "change.back", "text.size", "screen.turn", "compass.read",
            "assistant.voice",
            "setting.state", "sound.status",
            "battery.status", "storage.status", "clipboard.write", "settings.open", "media.control", "media.session",
            // What the phone plays, and on what: as its own controls on the lock screen.
            "music.find", "music.start", "music.library", "music.mode", "bluetooth.connect", "bluetooth.devices",
            "bluetooth.battery", "wifi.network", "phone.about",
            // An encyclopedia says nothing of whoever owns the phone.
            "wiki.answer", "wiki.fact", "wiki.next", "wiki.save",
            "apps.open", "apps.find", "apps.actions", "contacts.find", "phone.dial", "phone.end", "phone.answer",
            "screen.off", "media.seek",
            "location.here", "places.saved", "places.remember", "alarm.next",
            "transit.departures", "transit.nearby", "transit.route", "transit.line", "transit.dial",
            "app.query", "content.query", "stopwatch.start", "stopwatch.stop", "stopwatch.status",
            "timers.change", "timers.start", "timers.stop", "timers.left",
            "automations.pause", "trigger.place", "condition.battery.below", "condition.charging",
            "condition.headphones", "condition.bluetooth", "condition.wifi", "condition.ringer", "condition.phone",
            "condition.place", "condition.app", "condition.internet", "condition.battery.above",
            // They say what they are told, and show nothing that is on the phone.
            "phone.vibrate", "notify.show", "speech.say", "hearing.fix", "clipboard.copy", "rotation.set",
            "screen.timeout",
            // Saving an automation tells what it waits for, and not what came.
            "trigger.alarm", "trigger.calendar.event", "trigger.calendar.change", "trigger.nfc", "trigger.app",
            "trigger.notification",
            "trigger.minyan",
            // The prayers of a synagogue are on its door.
            "minyanim.next", "minyanim.times", "minyanim.add", "minyanim.remind",
        )
        val platform = BuiltinCatalog.PLATFORM.map { it.id }.toSet()
        assertEquals("not decided yet", emptySet<String>(), platform - LockedPhone.PRIVATE - open)
        assertEquals("decided both ways", emptySet<String>(), LockedPhone.PRIVATE intersect open)
        val registry = factory.loadRegistry().registry
        val unknown = LockedPhone.PRIVATE.filter { it !in platform && registry.tool(it) == null }
        assertEquals("no such builtin or tool", emptyList<String>(), unknown)
    }
}
