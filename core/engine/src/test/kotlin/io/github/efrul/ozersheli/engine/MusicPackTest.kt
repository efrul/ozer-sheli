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
 * The pack of the music itself: a name alone goes to the player as it is, and an album or a folder to the library that
 * the player shows. On a real player an album once played while the answer said that no player was found, because the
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
    private val launcher = RecordingLauncher()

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
        listOf(start),
        launcher,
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
    fun `a name alone goes to the player, the one that was named`() = runTest {
        say("תנגן את הגפן")
        val sent = launcher.launched.single()
        assertEquals("android.media.action.MEDIA_PLAY_FROM_SEARCH", sent.action)
        assertEquals(ExtraValue.Str("הגפן"), sent.extras["query"])
        assertEquals(null, sent.packageName)
        say("תנגן את הגפן במוזיקולט")
        assertEquals("in.krosbits.musicolet", launcher.launched.last().packageName)
    }

    @Test
    fun `several albums are rows to choose from, by words as well`() = runTest {
        rows = listOf("הופעה חיה", "בוקר").map { mapOf("name" to it, "request" to "לנגן את האלבום $it") }
        val which = say("תנגן את האלבום הופעה חיה")
        assertEquals(listOf("הופעה חיה", "בוקר"), which.rows.map { it.title })
        rows = emptyList()
        assertEquals("מנגן את הופעה חיה.", say("הראשון").say)
    }
}
