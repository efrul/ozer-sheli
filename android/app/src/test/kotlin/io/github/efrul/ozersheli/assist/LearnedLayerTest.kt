package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.ValueSpan
import io.github.efrul.ozersheli.nlu.learned.ToolNet
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.learningLines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The network that the APK carries (learnTools), and the packs that a phone learns by itself. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LearnedLayerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val assets = ApplicationProvider.getApplicationContext<Application>().assets
    private val imported by lazy { File(folder.root, "imported") }
    private val learned by lazy { File(folder.root, "learned") }

    /** The files of the layer that were opened, in order. */
    private val opened = mutableListOf<String>()

    /** A layer that follows the packs at once. [onOpen] is told of a file before it is read. */
    private fun layer(onOpen: LearnedLayer.(String) -> Unit = {}): LearnedLayer {
        lateinit var layer: LearnedLayer
        layer = LearnedLayer(learned, CoroutineScope(Job()), Dispatchers.Unconfined) {
            opened += it
            layer.onOpen(it)
            assets.open("nlu/learned/$it")
        }
        return layer
    }

    private fun registry(): SkillRegistry = EngineFactory(assets, PackStore(imported)).loadRegistry().registry

    private fun LearnedLayer.first(text: String) = guess(text).tools.firstOrNull()?.toolId

    /** Installs a pack whose one tool, `coffee.make`, asks for coffee. */
    private fun install(sentence: String = "תכין [לי] {drink} [במכונה]") {
        val dir = File(imported, "my.coffee").apply { mkdirs() }
        File(dir, "pack.yaml").writeText(
            """
            format: ozer-pack/1
            id: my.coffee
            version: 1.0.0
            name: { he: "קפה" }
            engine: ">=0.1.0"
            category: info/calc
            tools:
              - id: coffee.make
                kind: action
                name: { he: "להכין קפה" }
                params:
                  drink: { type: text, required: true }
                run:
                  builtin: calc.evaluate
                  args: { expression: "2 ועוד 2" }
                say: { he: "הכנתי" }
                sentences:
                  he:
                    - "$sentence"
                examples:
                  - { text: "תכין לי קפוצ'ינו", params: { drink: "קפוצ'ינו" } }
                  - { text: "תכין אספרסו כפול", params: { drink: "אספרסו כפול" } }
                  - { text: "תכין לי קפה שחור במכונה", params: { drink: "קפה שחור" } }
            """.trimIndent(),
        )
        File(dir, "install.json").writeText(
            """{"id":"my.coffee","version":"1.0.0","name":"קפה","trust":"IMPORTED","signature":"UNSIGNED",""" +
                """"tools":1,"installedAt":1,"manifest":"pack.yaml"}""",
        )
    }

    @Test
    fun `the network of the APK knows every tool of the bundled packs`() {
        val net = assets.open("nlu/learned/net.bin").use { ToolNet.read(it.readBytes().inputStream()) }
        val asked = registry().learningLines().map { it.tool }.toSet()
        assertEquals(emptySet<String>(), asked - net.tools.toSet())
    }

    @Test
    fun `guesses a request that no sentence has, once it follows the packs`() {
        val layer = layer()
        assertEquals(Guess.NOTHING, layer.guess(EARLY))
        layer.follow(registry())
        assertEquals("alarm.set", layer.first(EARLY))
        assertEquals("nothing was added, and nothing is learned", listOf("net.bin", "values.bin"), opened)
    }

    @Test
    fun `learns an imported pack once, and forgets it when it is removed`() {
        install()
        layer().run {
            follow(registry())
            assertEquals("coffee.make", first("בא לי שתכין לי הפוך גדול"))
        }
        val file = learned.list().orEmpty().single()
        assertEquals(listOf("net.bin", "values.bin", "lines.tsv"), opened)

        // The next time the app starts.
        opened.clear()
        layer().run {
            follow(registry())
            assertEquals("coffee.make", first("בא לי שתכין לי הפוך גדול"))
        }
        assertEquals("read from the file, and not learned again", listOf("net.bin", "values.bin"), opened)

        // An update of the pack is another thing to learn, and takes the place of the first.
        install(sentence = "תמזוג [לי] {drink}")
        val layer = layer()
        layer.follow(registry())
        assertTrue(file !in learned.list().orEmpty() && learned.list().orEmpty().size == 1)

        File(imported, "my.coffee").deleteRecursively()
        layer.follow(registry())
        assertEquals(emptyList<String>(), learned.list().orEmpty().toList())
        assertTrue(layer.guess("תכין לי קפוצ'ינו").tools.none { it.toolId == "coffee.make" })
    }

    @Test
    fun `knows the other tools while a pack is learned, and stops when the pack is gone`() {
        install()
        val meanwhile = mutableListOf<String?>()
        val layer = layer { name ->
            if (name == "lines.tsv") {
                meanwhile += first(EARLY)
                File(imported, "my.coffee").deleteRecursively()
                follow(registry())
            }
        }
        layer.follow(registry())
        assertEquals(listOf<String?>("alarm.set"), meanwhile)
        assertEquals("the learning was given up", emptyList<String>(), learned.list().orEmpty().toList())
        assertTrue(layer.guess("תכין לי קפוצ'ינו").tools.none { it.toolId == "coffee.make" })
    }

    @Test
    fun `without a network that can be read, nothing is guessed`() {
        val layer = LearnedLayer(learned, CoroutineScope(Job()), Dispatchers.Unconfined) { throw IOException("no $it") }
        layer.follow(registry())
        assertEquals(Guess.NOTHING, layer.guess("תעיר אותי בשבע"))
    }

    /** What the assistant answers to [text], with the packs that are installed now. */
    private suspend fun answer(text: String): Response = EngineFactory(assets, PackStore(imported)).create(
        emptyList(),
        object : IntentLauncher {
            override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.Launched
        },
        AllCapabilities,
        Clock.fixed(Instant.parse("2026-12-16T06:00:00Z"), ZoneId.of("Asia/Jerusalem")),
        learned = layer(),
    ).handle(Request(text, now = LocalDateTime.of(2026, 12, 16, 8, 0)))

    @Test
    fun `the engine offers what the layer guessed`() = runTest {
        assertEquals("alarm.set", answer(EARLY).offered())
    }

    @Test
    fun `the free text of a request that was guessed is found in it`() {
        val layer = layer()
        layer.follow(registry())
        val words = "אסור לי לשכוח לקנות חלב".split(' ')
        val span = layer.locate("reminders.create", SlotType.TEXT, words, taken = emptySet(), most = words.size)
        assertEquals(ValueSpan(3..4, afterLetter = false), span)
    }

    /** The tool that is asked about first. With no other that may have been meant, the question is about it alone. */
    private fun Response.offered(): String? = when (this) {
        is Response.DidYouMean -> options.first().toolId
        is Response.NeedsConfirmation -> card?.toolId
        else -> null
    }

    @Test
    fun `an imported pack is offered in the words of people, which it does not have`() = runTest {
        val coffee = listOf("אני צריכה קפה דחוף", "תעשה לי כוס קפה", "תדליקי את מכונת הקפה")
        // Nothing is done for coffee, also when a sentence takes it for something else ("תעשה לי … " is of the media tool).
        for (text in coffee) assertFalse(text, answer(text) is Response.Done)
        install()
        for (text in coffee) {
            assertEquals(text, "coffee.make", answer(text).offered())
        }
    }

    private companion object {
        /** A request that no sentence of a pack has, and the layer is sure of. */
        const val EARLY = "מחר אני חייבת לקום בשש וחצי"
    }
}
