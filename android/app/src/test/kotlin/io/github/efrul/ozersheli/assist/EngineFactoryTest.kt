package io.github.efrul.ozersheli.assist

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.CapabilityChecker
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.executors.PlacesSaved
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The real engine, built from the packs and the lexicon that the APK carries (prepareOzerAssets). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class EngineFactoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val assets = ApplicationProvider.getApplicationContext<Application>().assets
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val clock = Clock.fixed(Instant.parse("2026-12-16T06:00:00Z"), zone)
    private val now = LocalDateTime.of(2026, 12, 16, 8, 0)

    private class Recording(override val id: String, private val data: Map<String, Any?> = emptyMap()) : Builtin {
        val calls = mutableListOf<Map<String, Any?>>()

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            calls += args
            return BuiltinResult(data = data + args, undo = {})
        }
    }

    private class Launcher : IntentLauncher {
        val launched = mutableListOf<ResolvedIntent>()

        override suspend fun launch(intent: ResolvedIntent): LaunchResult {
            launched += intent
            return LaunchResult.Launched
        }
    }

    private fun factory(store: PackStore = PackStore(File(folder.root, "imported"))) = EngineFactory(assets, store)

    @Test
    fun `loads the bundled packs, the categories and the lexicon`() {
        val loaded = factory().loadRegistry()
        assertEquals(emptyList<String>(), loaded.problems)
        val packs = loaded.registry.packs.map { it.pack.id }
        assertTrue(packs.toString(), "core.reminders" in packs && "core.hebcal" in packs && packs.size >= 13)
        assertNotNull(loaded.registry.tool("calls.log"))
        assertTrue(loaded.registry.globalLexicon.verbs.isNotEmpty())
    }

    @Test
    fun `understands requests and runs them through builtins and intents`() = runTest {
        val reminders = Recording("reminders.create")
        val launcher = Launcher()
        val engine = factory().create(listOf(reminders), launcher, AllCapabilities, clock)

        val reminder = engine.handle(Request("תזכיר לי מחר בשמונה לקנות חלב", now = now)) as Response.Done
        assertEquals("כיוונתי תזכורת מחר ב-08:00: לקנות חלב", reminder.say)
        assertEquals("לקנות חלב", reminders.calls.single()["text"])

        engine.handle(Request("תפתח את יומן השיחות", now = now))
        assertEquals("vnd.android.cursor.dir/calls", launcher.launched.single().type)

        val sum = engine.handle(Request("כמה זה 15 כפול 4", now = now)) as Response.Done
        assertTrue(sum.say, sum.say.endsWith("60"))

        val hebrew = engine.handle(Request("מה התאריך העברי היום", now = now)) as Response.Done
        assertTrue(hebrew.say, "טבת" in hebrew.say || "כסלו" in hebrew.say)
    }

    @Test
    fun `home without Waze is the address saved in the settings`() = runTest {
        /** Waze is not installed: its intent has no handler, and the tools that require it are left out. */
        val noWaze = object : IntentLauncher {
            val launched = mutableListOf<ResolvedIntent>()

            override fun handles(intent: ResolvedIntent) = intent.packageName != "com.waze"

            override suspend fun launch(intent: ResolvedIntent): LaunchResult {
                if (!handles(intent)) return LaunchResult.NoHandler
                launched += intent
                return LaunchResult.Launched
            }
        }
        val capabilities = object : CapabilityChecker {
            override fun isInstalled(packageName: String) = packageName != "com.waze"

            override fun hasPermission(permission: String) = true

            override val sdkInt = 36
        }
        var home: String? = "הרצל 10, ירושלים"
        val places = PlacesSaved { listOf(SavedPlace(SavedPlace.HOME, address = home), SavedPlace(SavedPlace.WORK)) }
        val engine = factory().create(listOf(places), noWaze, capabilities, clock)

        val done = engine.handle(Request("תנווט הביתה", now = now)) as Response.Done
        assertEquals("פתחתי ניווט הביתה.", done.say)
        assertEquals("google.navigation:q=" + Uri.encode("הרצל 10, ירושלים"), noWaze.launched.single().data)

        home = null
        val failed = engine.handle(Request("תנווט הביתה", now = now)) as Response.Failed
        assertTrue(failed.say, "מקומות" in failed.say)
        assertEquals(1, noWaze.launched.size)
    }

    @Test
    fun `a place of the user's own is understood and navigated to`() = runTest {
        var saved = listOf(
            SavedPlace(SavedPlace.HOME),
            SavedPlace(SavedPlace.WORK),
            SavedPlace("1", "סבתא", address = "הנביאים 5, חיפה"),
            SavedPlace("2", "חדר כושר", position = SavedPosition(31.78, 35.21)),
        )
        val factory = EngineFactory(assets, PackStore(File(folder.root, "imported"))) { saved.names() }
        val launcher = Launcher()
        val entities = PlaceResolver { saved }
        val builtins = listOf(PlacesSaved { saved })
        suspend fun ask(text: String): String {
            launcher.launched.clear()
            val engine = factory.create(builtins, launcher, AllCapabilities, clock, entities = entities)
            return engine.handle(Request(text, now = now)).let { (it as? Response.Done)?.say ?: it.toString() }
        }

        assertEquals("פתחתי ניווט לסבתא.", ask("תנווטו לסבתא"))
        val address = Uri.encode("הנביאים 5, חיפה")
        assertEquals("https://waze.com/ul?q=$address&navigate=yes", launcher.launched.single().data)
        // Waze takes a position in a field of its own.
        assertEquals("פתחתי ניווט לחדר כושר.", ask("נווט לחדר כושר"))
        assertEquals("https://waze.com/ul?ll=31.78%2C35.21&navigate=yes", launcher.launched.single().data)
        // Said inside a request of another kind, it is found as well.
        ask("תנווט לסבתא בגוגל מפות")
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=$address&travelmode=driving&dir_action=navigate",
            launcher.launched.single().data,
        )
        // "לסבתא" alone is a request only for a place that is there.
        assertEquals("פתחתי ניווט לסבתא.", ask("לסבתא"))
        saved = saved.dropLast(2)
        assertFalse(ask("לסבתא").startsWith("פתחתי ניווט"))
        ask("תנווטו לסבתא")
        assertEquals("https://waze.com/ul?q=" + Uri.encode("סבתא") + "&navigate=yes", launcher.launched.single().data)
    }

    @Test
    fun `the packs are read again only when a place has another name`() {
        var saved = listOf(SavedPlace("1", "סבתא"))
        val factory = EngineFactory(assets, PackStore(File(folder.root, "imported"))) { saved.names() }
        val first = factory.loadRegistry()
        saved = listOf(SavedPlace("1", "סבתא", address = "הנביאים 5, חיפה"))
        assertSame(first, factory.loadRegistry())
        saved = listOf(SavedPlace("1", "סבתא רחל"))
        val renamed = factory.loadRegistry()
        assertNotSame(first, renamed)
        val entry = renamed.registry.listEntries("navigate.home", "place").orEmpty().first { it.id == "1" }
        assertEquals(listOf("לסבתא רחל", "אל סבתא רחל"), entry.synonyms)
    }

    @Test
    fun `imported packs join the bundled ones`() = runTest {
        val root = File(folder.root, "imported")
        File(root, "my.pack").mkdirs()
        File(root, "my.pack/pack.yaml").writeText(
            """
            format: ozer-pack/1
            id: my.pack
            version: 1.0.0
            name: { he: "בדיקה" }
            engine: ">=0.1.0"
            category: info/calc
            tools:
              - id: my.greet
                kind: query
                name: { he: "שלום" }
                params: {}
                run:
                  builtin: calc.evaluate
                  args: { expression: "2 ועוד 2" }
                say:
                  he: "שלום! {result.text}"
                sentences:
                  he:
                    - "תגיד שלום לבדיקה"
            """.trimIndent(),
        )
        File(root, "my.pack/install.json").writeText(
            """{"id":"my.pack","version":"1.0.0","name":"בדיקה","trust":"IMPORTED","signature":"UNSIGNED",""" +
                """"tools":1,"installedAt":1,"manifest":"pack.yaml"}""",
        )
        val engine = factory(PackStore(root)).create(emptyList(), Launcher(), AllCapabilities, clock)
        val done = engine.handle(Request("תגיד שלום לבדיקה", now = now)) as Response.Done
        assertEquals("שלום! 4", done.say)
    }

    @Test
    fun `an update of a built-in pack loads in its place`() {
        val root = File(folder.root, "imported")

        /** The core.calc that loads when the store holds [version] installed with [trust], and the problems. */
        fun calc(version: String, trust: String): Pair<InstalledPack, List<String>> {
            importCalc(root, version, trust)
            val loaded = factory(PackStore(root)).loadRegistry()
            return loaded.registry.packs.single { it.pack.id == "core.calc" } to loaded.problems
        }

        // The bundled version changes with every release of the pack, so the test reads it rather than naming it.
        val bundled = factory(PackStore(File(folder.root, "empty"))).loadRegistry().registry.packs
            .single { it.pack.id == "core.calc" }.pack.version
        val (newer, problems) = calc("99.0.0", "OFFICIAL")
        assertEquals("99.0.0", newer.pack.version)
        assertEquals(PackSource.OFFICIAL, newer.source)
        assertEquals("the whole pack is replaced", listOf("calc.hello"), newer.pack.tools.map { it.id })
        assertEquals(emptyList<String>(), problems)

        val (same, _) = calc(bundled, "OFFICIAL")
        assertEquals("on the same version the import, as the updates screen shows", PackSource.OFFICIAL, same.source)

        val (older, _) = calc("0.0.9", "OFFICIAL")
        assertEquals(PackSource.BUNDLED, older.source)
        assertTrue("calc.percent" in older.pack.tools.map { it.id })

        val (unsigned, refused) = calc("999.0.0", "IMPORTED")
        assertEquals("an unsigned core id never takes a built-in pack's place", PackSource.BUNDLED, unsigned.source)
        assertTrue(refused.toString(), refused.any { "reserved id" in it })
    }

    @Test
    fun `the packs are read once, and again when the imported ones change`() {
        val root = File(folder.root, "imported")
        importCalc(root, "99.0.0", "OFFICIAL")
        val store = PackStore(root)
        val factory = factory(store)
        val first = factory.loadRegistry()
        assertSame(first, factory.loadRegistry())

        assertTrue(store.remove("core.calc"))
        val calc = factory.loadRegistry().registry.packs.single { it.pack.id == "core.calc" }
        assertEquals(PackSource.BUNDLED, calc.source)
    }

    /** Writes core.calc [version] into the store at [root] as if it was installed with [trust]. */
    private fun importCalc(root: File, version: String, trust: String) {
        val dir = File(root, "core.calc").apply { mkdirs() }
        File(dir, "pack.yaml").writeText(
            """
            format: ozer-pack/1
            id: core.calc
            version: $version
            name: { he: "מחשבון" }
            engine: ">=0.1.0"
            category: info/calc
            tools:
              - id: calc.hello
                kind: query
                name: { he: "שלום" }
                params: {}
                run:
                  builtin: calc.evaluate
                  args: { expression: "2 ועוד 2" }
                say:
                  he: "{result.text}"
                sentences:
                  he:
                    - "תגיד שלום למחשבון"
            """.trimIndent(),
        )
        val signature = if (trust == "OFFICIAL") "VERIFIED" else "UNSIGNED"
        File(dir, "install.json").writeText(
            """{"id":"core.calc","version":"$version","name":"מחשבון","trust":"$trust","signature":"$signature",""" +
                """"tools":1,"installedAt":1,"manifest":"pack.yaml"}""",
        )
    }
}
