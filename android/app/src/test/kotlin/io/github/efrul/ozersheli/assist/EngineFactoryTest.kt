package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.packs.PackStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/** The real engine, built from the packs and the lexicon that the APK carries (copyOzerAssets). */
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
}
