package io.github.efrul.ozersheli.wiki

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.ExtraValue
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.executors.WikiAnswer
import io.github.efrul.ozersheli.executors.WikiNext
import io.github.efrul.ozersheli.executors.WikiTalk
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.zim.ChannelSource
import io.github.efrul.ozersheli.zim.Encyclopedia
import io.github.efrul.ozersheli.zim.ZimFile
import io.github.efrul.ozersheli.zim.ZimWriter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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

/** Requests to `core.wiki`, through the packs that the APK carries: what is said, what is offered, and what is opened. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class WikiAnswersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var file: File? = null

    private val source = object : WikiSource {
        override suspend fun <T> read(block: (Encyclopedia) -> T): T? =
            file?.let { Encyclopedia(ZimFile.open(ChannelSource.of(it))).use(block) }
    }

    private val searched = mutableListOf<String?>()
    private val played = mutableListOf<Any?>()

    private val launcher = object : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult {
            searched += (intent.extras["query"] as? ExtraValue.Str)?.value
            return LaunchResult.Launched
        }
    }

    private val player = object : Builtin {
        override val id = "media.control"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            played += args["command"]
            return BuiltinResult()
        }
    }

    private val engine: AssistantEngine by lazy {
        val talk = WikiTalk()
        EngineFactory(
            ApplicationProvider.getApplicationContext<Application>().assets,
            PackStore(File(folder.root, "imported")),
        ).create(
            listOf(WikiAnswer(source, talk), WikiNext(talk), player),
            launcher,
            AllCapabilities,
            Clock.fixed(Instant.parse("2026-12-27T18:00:00Z"), ZoneId.of("Asia/Jerusalem")),
        )
    }

    private suspend fun ask(text: String) =
        engine.handle(Request(text, now = LocalDateTime.parse("2026-12-27T20:00"))) as Response.Done

    private fun choose() {
        val long = "הסוכר שנוצר משמש את הצמח לגדילה, והחמצן נפלט לאוויר דרך הפיוניות שבעלים. "
        file = ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .article("פוטוסינתזה", "<p>פוטוסינתזה היא תהליך שבו צמח מייצר סוכר.</p><p>${long.repeat(4)}</p>")
            .article("תות (פרי)", "<p>תות הוא פרי.</p>")
            .article("תות (סדרה)", "<p>תות היא סדרה.</p>")
            .writeTo(folder.newFile("wiki.zim"))
    }

    @Test
    fun `without a file the web is searched, as before there was one`() = runTest {
        assertEquals("פתחתי חיפוש ברשת.", ask("מה זה פוטוסינתזה").say)
        assertEquals(listOf<String?>("פוטוסינתזה"), searched)
    }

    @Test
    fun `an article is said, and goes on`() = runTest {
        choose()
        val answer = ask("מה זה פוטוסינתזה")
        assertTrue(answer.say, answer.say.startsWith("פוטוסינתזה, מתוך ויקיפדיה."))
        assertEquals(listOf("המשך", "לחפש ברשת"), answer.followUps.map { it.label })
        var last = ask("המשך")
        assertTrue(last.say, last.say.startsWith("פוטוסינתזה, המשך."))
        while (last.followUps.any { it.label == "המשך" }) last = ask("תמשיכי לקרוא")
        assertEquals("זה כל מה שיש בקובץ על פוטוסינתזה.", ask("ספר לי עוד").say)
        assertEquals(emptyList<Any?>(), searched + played)
    }

    @Test
    fun `one of several meanings is picked by its row or by its name`() = runTest {
        choose()
        val which = ask("מה זה תות")
        assertEquals(listOf("תות (סדרה)", "תות (פרי)"), which.rows.map { it.title })
        assertTrue(ask(which.rows[1].request!!).say.endsWith("תות הוא פרי."))
        ask("מה זה תות")
        assertTrue(ask("הסדרה").say.endsWith("תות היא סדרה."))
    }

    @Test
    fun `what the file does not have is offered to the web, and not sent there`() = runTest {
        choose()
        val nothing = ask("מי היה הרצל")
        assertEquals("אין ערך על \"הרצל\" בוויקיפדיה שבטלפון.", nothing.say)
        assertEquals("לחפש בגוגל הרצל", nothing.followUps.single().text)
        assertEquals(emptyList<String?>(), searched)
    }

    @Test
    fun `with no article open, going on is for the player`() = runTest {
        choose()
        assertEquals("המשכתי לנגן.", ask("תמשיך").say)
        assertEquals(listOf<Any?>("play"), played)
    }
}
