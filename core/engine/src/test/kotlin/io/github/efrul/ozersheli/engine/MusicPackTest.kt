package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.nio.file.Path

/**
 * The pack of the music itself: a name alone is what the player has by it, or else what the user says that it is, and an
 * album or a folder goes to the library that the player shows. On a real player an album once played while the answer said that no player was found, because the
 * step that was not needed counted as a failure.
 */
class MusicPackTest {
    private val asked = mutableListOf<Map<String, Any?>>()
    private var rows = emptyList<Map<String, String>>()

    private val start = FakeBuiltin("music.start") { args ->
        asked += args
        val text = if (rows.isEmpty()) "מנגן את ${args["name"]}." else "איזה אלבום לנגן?"
        BuiltinResult(data = mapOf("done" to rows.isEmpty(), "items" to rows, "text" to text))
    }

    /** What the player has by the name; null when it does not tell. */
    private var has: String? = null

    /** Answers as the builtin of the phone does (`MusicFind`). */
    private val find = object : Builtin {
        override val id = "music.find"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val kind = (args["kind"] as? String)?.ifEmpty { null }
            val said = kind.takeIf { "kind" !in context.kept }
            val ordered = !(args["order"] as? String).isNullOrEmpty()
            val known = said ?: has ?: kind
            if (known == null && !ordered &&
                context.mayAsk
            ) {
                return BuiltinResult(ok = false, error = "?", asks = "kind")
            }
            return BuiltinResult(data = mapOf("kind" to known, "search" to (known == null && !ordered)))
        }
    }
    private val launcher = RecordingLauncher()
    private val choices = MemoryChoiceStore()

    private fun play(name: String, vararg more: Pair<String, String>): List<Interpretation> {
        val params: List<Pair<String, SlotValue>> = more.map { (key, id) -> key to SlotValue.Enum(id, id) }
        return listOf(interpretation("music.play", "query" to SlotValue.Text(name), *params.toTypedArray()))
    }

    private val engine = DefaultAssistantEngine(
        TableRecognizer(
            mapOf(
                "תנגן את הגפן" to play("הגפן"),
                "תנגן את הגפן במוזיקולט" to play("הגפן", "player" to "in.krosbits.musicolet"),
                "תנגן את האלבום הופעה חיה" to play("הופעה חיה", "kind" to "album"),
                "לנגן את האלבום הופעה חיה" to play("הופעה חיה", "kind" to "album"),
                "תנגן את הגפן בסדר אקראי" to play("הגפן", "order" to "shuffle"),
                "תערבב את הגפן" to play("הגפן", "mix" to "shuffle"),
            ),
        ),
        SkillRegistry.build(
            listOf(InstalledPack(PackLoader.load(Path.of("../../skills/core.music")).pack!!)),
            builtins = EngineFixtures.specs,
        ),
        listOf(find, start),
        launcher,
        options = EngineOptions(choices = choices),
    )

    private suspend fun say(text: String) =
        assertInstanceOf(Response.Done::class.java, engine.handle(Request(text, now = NOW)))

    @Test
    fun `an album goes to the library, and what is not needed does not fail it`() = runTest {
        assertEquals("מנגן את הופעה חיה.", say("תנגן את האלבום הופעה חיה").say)
        assertEquals("album", asked.single()["kind"])
        assertEquals("nothing", launcher.launched.joinToString().ifEmpty { "nothing" }, "no screen was opened")
        for (shuffled in listOf("תנגן את הגפן בסדר אקראי", "תערבב את הגפן")) {
            say(shuffled)
            assertEquals("shuffle", asked.last()["order"], shuffled)
        }
        assertEquals(0, launcher.launched.size)
    }

    @Test
    fun `a name alone is what the player has by it, without a question`() = runTest {
        has = "artist"
        say("תנגן את הגפן")
        assertEquals("artist", asked.single()["kind"])
        assertEquals(0, launcher.launched.size)
        // What is usually meant is not what this name is.
        choices.set(KIND, "song")
        say("תנגן את הגפן במוזיקולט")
        assertEquals("artist", asked.last()["kind"])
        assertEquals("in.krosbits.musicolet", asked.last()["player"])
    }

    @Test
    fun `a name that the player does not tell of is asked about, and the answer can be kept`() = runTest {
        val question = engine.handle(Request("תנגן את הגפן", now = NOW))
        assertInstanceOf(Response.NeedsInput::class.java, question)
        assertEquals("שיר, אמן, אלבום או תיקייה?", (question as Response.NeedsInput).question)
        assertEquals(listOf("שיר", "אמן", "אלבום", "תיקייה", "תמיד שיר", "תמיד אמן"), question.suggestions)
        assertEquals(emptyList<Any>(), asked)
        assertEquals("מנגן את הגפן.", say("אלבום").say)
        assertEquals("album", asked.last()["kind"])
        assertEquals(null, choices.get(KIND))

        engine.handle(Request("תנגן את הגפן", now = NOW))
        assertEquals("מנגן את הגפן. מעכשיו תמיד שיר.", say("תמיד שיר").say)
        assertEquals("song", choices.get(KIND))
        say("תנגן את הגפן")
        assertEquals("song", asked.last()["kind"])
        // What was said goes before what is usually meant.
        say("תנגן את האלבום הופעה חיה")
        assertEquals("album", asked.last()["kind"])
    }

    @Test
    fun `where nobody can answer, a name alone goes to the player`() = runTest {
        val plan = PlanBuilder.single(play("הגפן").single(), "תנגן את הגפן")
        engine.run(plan, "הגפן")
        val sent = launcher.launched.single()
        assertEquals("android.media.action.MEDIA_PLAY_FROM_SEARCH", sent.action)
        assertEquals(ExtraValue.Str("הגפן"), sent.extras["query"])
        assertEquals(null, sent.packageName)
    }

    @Test
    fun `several albums are rows to choose from, by words as well`() = runTest {
        rows = listOf("הופעה חיה", "בוקר").map { mapOf("name" to it, "request" to "לנגן את האלבום $it") }
        val which = say("תנגן את האלבום הופעה חיה")
        assertEquals(listOf("הופעה חיה", "בוקר"), which.rows.map { it.title })
        rows = emptyList()
        assertEquals("מנגן את הופעה חיה.", say("הראשון").say)
    }

    private companion object {
        /** Where the answer to "שיר, אמן, אלבום או תיקייה?" is kept. */
        const val KIND = "core.music/music_named"
    }
}
