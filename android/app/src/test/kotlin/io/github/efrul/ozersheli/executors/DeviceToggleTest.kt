package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.RootLog
import io.github.efrul.ozersheli.platform.RootShell
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.SecureWriter
import io.github.efrul.ozersheli.platform.ShellResult
import io.github.efrul.ozersheli.platform.SwitchStates
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** `device.toggle`: secure settings, then root, then the setting's panel. */
class DeviceToggleTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T20:00"))

    private class Root(var available: Boolean = true, var answer: Boolean = true) : RootShell {
        val commands = mutableListOf<String>()

        override fun available() = available

        override suspend fun run(command: String): ShellResult {
            commands += command
            return ShellResult(answer)
        }
    }

    private class Secure(var granted: Boolean = false) : SecureWriter {
        val written = mutableMapOf<String, Int>()

        override fun granted() = granted

        override fun putSecureInt(name: String, value: Int): Boolean {
            written[name] = value
            return true
        }
    }

    private val root = Root()
    private val secure = Secure()
    private var rootOn = false
    private val panels = mutableListOf<String>()
    private var opened = Screens.Opened.NOW
    private val current = mutableMapOf<String, Boolean>()
    private var scheduled = false
    private val toggle = DeviceToggle(
        root,
        secure,
        rootEnabled = { rootOn },
        openPanel = {
            panels += it
            opened
        },
        states = object : SwitchStates {
            override fun isOn(setting: String) = current[setting]

            override fun isScheduled(setting: String) = scheduled
        },
    )

    private suspend fun run(setting: String, on: String) =
        toggle.invoke(mapOf("setting" to setting, "on" to on), context)

    @Test
    fun `without root or secure settings, the panel opens and says why`() = runTest {
        val wifi = run("wifi", "on")
        assertTrue(wifi.error, wifi.ok)
        assertEquals("panel", wifi.data["via"])
        assertEquals(listOf("wifi"), panels)
        assertEquals(
            "פתחתי את ההגדרות של וויפי: בלי פעולות רוט, אנדרואיד לא מאפשר לשנות את זה מכאן.",
            wifi.data["text"],
        )
        assertTrue("nothing ran as root while it is off", root.commands.isEmpty())
        assertEquals("פתחתי את ההגדרות.", run("notifications", "off").data["text"])
    }

    @Test
    fun `with root on, the command of the closed list runs`() = runTest {
        rootOn = true
        assertEquals("הפעלתי וויפי.", run("wifi", "on").data["text"])
        assertEquals("כיביתי מצב טיסה.", run("airplane", "off").data["text"])
        assertEquals("root", run("dark_mode", "on").data["via"])
        assertEquals(
            listOf(
                "cmd wifi set-wifi-enabled enabled",
                "cmd connectivity airplane-mode disable",
                "cmd uimode night yes",
            ),
            root.commands,
        )
        root.answer = false
        assertEquals("device.toggle: root_failed", run("bluetooth", "on").error)
        root.available = false
        assertEquals("panel", run("nfc", "on").data["via"])
    }

    @Test
    fun `a secure setting is written without root`() = runTest {
        secure.granted = true
        val night = run("night_light", "on")
        assertEquals("secure", night.data["via"])
        assertEquals(mapOf("night_display_activated" to 1), secure.written)
        assertEquals("הפעלתי אור לילה.", night.data["text"])
        assertEquals("Wi-Fi has no secure setting", "panel", run("wifi", "off").data["via"])
    }

    @Test
    fun `toggle switches a setting over, and opens the panel when its state is unknown`() = runTest {
        rootOn = true
        current["wifi"] = true
        current["airplane"] = false
        assertEquals("כיביתי וויפי.", run("wifi", "toggle").data["text"])
        assertEquals("הפעלתי מצב טיסה.", run("airplane", "toggle").data["text"])
        assertEquals(
            listOf("cmd wifi set-wifi-enabled disabled", "cmd connectivity airplane-mode enable"),
            root.commands,
        )
        val bluetooth = run("bluetooth", "toggle")
        assertEquals("nothing guesses a direction", "panel", bluetooth.data["via"])
        // Root is there: it is the state that is not known.
        assertEquals(
            "פתחתי את ההגדרות של בלוטות׳, כי לא ידוע לי מה המצב עכשיו. אפשר גם לבקש להדליק או לכבות.",
            bluetooth.data["text"],
        )
        assertEquals(listOf("bluetooth"), panels)
        assertEquals(2, root.commands.size)
    }

    /** From the trial of 2026-12-25: battery saver was turned on again and again while it was on. */
    @Test
    fun `what is already so stays, and the answer says it`() = runTest {
        rootOn = true
        current["battery_saver"] = true
        current["internet"] = false
        val saver = run("battery_saver", "on")
        assertEquals("חיסכון בסוללה כבר דלוק.", saver.data["text"])
        assertEquals("none", saver.data["via"])
        assertEquals("נתונים סלולריים כבר כבויים.", run("internet", "off").data["text"])
        assertTrue(root.commands.isEmpty())
        assertEquals("כיביתי חיסכון בסוללה.", run("battery_saver", "toggle").data["text"])
        // Without root too: no panel for what needs no change.
        rootOn = false
        assertEquals("חיסכון בסוללה כבר דלוק.", run("battery_saver", "on").data["text"])
        assertTrue(panels.isEmpty())
    }

    @Test
    fun `a dry run says how it is switched, also when it is already so`() = runTest {
        current["wifi"] = true
        suspend fun via() =
            toggle.invoke(mapOf("setting" to "wifi", "on" to "on"), context.copy(dryRun = true)).data["via"]
        assertEquals("panel", via())
        rootOn = true
        assertEquals("root", via())
    }

    @Test
    fun `dark mode that was by the hours says that it no longer is`() = runTest {
        rootOn = true
        scheduled = true
        current["dark_mode"] = false
        val dark = run("dark_mode", "toggle")
        assertEquals("root", dark.data["via"])
        assertEquals(listOf("cmd uimode night yes"), root.commands)
        assertEquals("הפעלתי מצב כהה. עד עכשיו זה התחלף לבד לפי השעות, ומעכשיו זה קבוע.", dark.data["text"])
    }

    @Test
    fun `a panel that an automation may not open waits for a tap`() = runTest {
        opened = Screens.Opened.BY_TAP
        assertTrue(run("wifi", "on").waiting)
        opened = Screens.Opened.NO
        assertEquals("device.toggle: no_panel", run("wifi", "on").error)
        opened = Screens.Opened.NOW
        assertFalse(run("wifi", "on").waiting)
        rootOn = true
        opened = Screens.Opened.BY_TAP
        assertFalse("with root nothing opens", run("wifi", "on").waiting)
    }

    @Test
    fun `a dry run changes nothing, and on is required`() = runTest {
        rootOn = true
        val dry = toggle.invoke(mapOf("setting" to "wifi", "on" to "off"), context.copy(dryRun = true))
        assertEquals("root", dry.data["via"])
        assertTrue(root.commands.isEmpty())
        assertEquals("device.toggle: missing on", toggle.invoke(mapOf("setting" to "wifi"), context).error)
    }

    @Test
    fun `every root command is logged, newest last`() {
        val log = RootLog(File(folder.root, "root.log")) { ZoneId.of("Asia/Jerusalem") }
        log.add("cmd wifi set-wifi-enabled enabled", ok = true)
        log.add("svc nfc enable", ok = false)
        val lines = log.read()
        assertEquals(2, lines.size)
        assertTrue(lines[0], lines[0].endsWith("OK    cmd wifi set-wifi-enabled enabled"))
        assertTrue(lines[1], lines[1].endsWith("FAIL  svc nfc enable"))
        repeat(250) { log.add("id", ok = true) }
        assertEquals(200, log.read().size)
    }
}
