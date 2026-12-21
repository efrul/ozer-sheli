package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/**
 * A request said after listening for one tool ([Request.tool], `Listen` in ADR-0019): "שיר" hears a singer's name as
 * a song, even where an ordinary request would read it as a contact or an app.
 */
class ListenForToolTest {
    private val yaml =
        """
        format: ozer-pack/1
        id: test.listen
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "הקשבה" }
        category: tools
        tools:
          - id: music.play
            name: { he: "ניגון לפי שם" }
            params:
              query: { type: text, required: true, ask: { he: "מה לנגן?" } }
            run: { intent: { action: android.media.action.MEDIA_PLAY_FROM_SEARCH, data: "play:{query}" } }
            confirm: never
            say: { he: "ביקשתי מהנגן לנגן את {query}." }
          - id: phone.call
            name: { he: "התקשרות" }
            params:
              contact: { type: contact, required: true, ask: { he: "למי להתקשר?" } }
            run: { intent: { action: android.intent.action.DIAL, data: "tel:{contact}" } }
            confirm: never
            say: { he: "מתקשרים." }
          - id: apps.open
            name: { he: "פתיחת אפליקציה" }
            params: { app: { type: app, required: true } }
            run: { intent: { action: android.intent.action.MAIN, data: "app:{app}" } }
            say: { he: "פתחתי את {app}." }
        """.trimIndent()

    private val registry = PackLoader.parsePack(yaml).let { parsed ->
        check(parsed.issues.isEmpty()) { parsed.issues.joinToString("\n") { it.format() } }
        SkillRegistry.build(listOf(InstalledPack(parsed.pack!!)))
    }

    private fun contact(name: String, score: Double) =
        Interpretation("phone.call", mapOf("contact" to SlotValue.Entity(SlotType.CONTACT, name, name)), score)

    private fun app(name: String, score: Double) =
        Interpretation("apps.open", mapOf("app" to SlotValue.Entity(SlotType.APP, name, name)), score)

    private fun song(query: String, score: Double) =
        Interpretation("music.play", mapOf("query" to SlotValue.Text(query)), score)

    private val recognizer = TableRecognizer(
        mapOf(
            // A made-up singer who shares a name with a contact and with an app.
            "נגה ברק" to listOf(contact("נגה ברק", 0.95), app("נגה ברק", 0.7)),
            // The song is there, behind a stronger reading of another tool.
            "תנגן את גלעד שחר" to listOf(contact("גלעד שחר", 0.9), song("גלעד שחר", 0.6)),
            "דנה" to listOf(contact("דנה", 0.95)),
        ),
    )

    private val launcher = RecordingLauncher()

    private val engine = DefaultAssistantEngine(recognizer, registry, emptyList(), launcher)

    private suspend fun hear(text: String, tool: String?, vararg alternatives: String) =
        engine.handle(Request(text, alternatives.toList(), InputSource.VOICE, NOW, tool = tool))

    private fun opened() = launcher.launched.map { it.data }

    @Test
    fun `a name heard for the song tool is the song, though on its own it is a contact`() = runTest {
        assertInstanceOf(Response.Done::class.java, hear("נגה ברק", tool = null))
        assertEquals(listOf("tel:נגה ברק"), opened())

        assertInstanceOf(Response.Done::class.java, hear("נגה ברק", tool = "music.play"))
        assertEquals("play:נגה ברק", opened().last())
    }

    @Test
    fun `the tool's own reading wins over a stronger one of another tool`() = runTest {
        assertInstanceOf(Response.Done::class.java, hear("תנגן את גלעד שחר", tool = "music.play"))
        assertEquals(listOf("play:גלעד שחר"), opened())
    }

    @Test
    fun `a reading of the tool in another speech hypothesis is used`() = runTest {
        assertInstanceOf(Response.Done::class.java, hear("נגה ברק", "music.play", "תנגן את גלעד שחר"))
        assertEquals(listOf("play:גלעד שחר"), opened())
    }

    @Test
    fun `a contact heard for the call tool is called`() = runTest {
        assertInstanceOf(Response.Done::class.java, hear("דנה", tool = "phone.call"))
        assertEquals(listOf("tel:דנה"), opened())
    }

    @Test
    fun `nothing that can be the value asks the tool's question, and the answer for it goes to it`() = runTest {
        val asked = assertInstanceOf(Response.NeedsInput::class.java, hear("?", tool = "music.play"))
        assertEquals("מה לנגן?", asked.question)

        // The app sends the answer for the same tool, so a name that is also a contact stays the song.
        assertInstanceOf(Response.Done::class.java, hear("נגה ברק", tool = "music.play"))
        assertEquals(listOf("play:נגה ברק"), opened())
    }

    @Test
    fun `a tool that is not installed is an ordinary request`() = runTest {
        assertInstanceOf(Response.Done::class.java, hear("דנה", tool = "radio.play"))
        assertEquals(listOf("tel:דנה"), opened())
    }
}
