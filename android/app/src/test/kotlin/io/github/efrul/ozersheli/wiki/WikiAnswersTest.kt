package io.github.efrul.ozersheli.wiki

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.repo.NotesRepository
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
import io.github.efrul.ozersheli.executors.WikiFact
import io.github.efrul.ozersheli.executors.WikiNext
import io.github.efrul.ozersheli.executors.WikiSave
import io.github.efrul.ozersheli.executors.WikiTalk
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.zim.ChannelSource
import io.github.efrul.ozersheli.zim.Encyclopedia
import io.github.efrul.ozersheli.zim.Fact
import io.github.efrul.ozersheli.zim.ZimFile
import io.github.efrul.ozersheli.zim.ZimWriter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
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

    /** Whom `contacts.find` finds; null when the contacts have nobody. */
    private var contact: String? = null

    private val contacts = object : Builtin {
        override val id = "contacts.find"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val name = contact
            if (name == null && args["require"] == true) return BuiltinResult.fail("no contact")
            val card = name?.let { "$it: נייד 050-123-4567." }
            return BuiltinResult(
                data = mapOf("found" to (name != null), "name" to name, "ambiguous" to false, "card" to card),
            )
        }
    }

    /** What the calendar says of what is looked for in it; null when it is not there. */
    private var event: String? = null

    private val calendar = object : Builtin {
        override val id = "calendar.events"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) = BuiltinResult(
            data = mapOf(
                "count" to if (event == null) 0 else 1,
                "reminders" to 0,
                "text" to (event ?: "לא מצאתי ביומן \"${args["text"]}\"."),
            ),
        )
    }

    private val calls = object : Builtin {
        override val id = "calllog.find"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) = BuiltinResult.fail("no log")
    }

    private val clock = Clock.fixed(Instant.parse("2026-12-27T18:00:00Z"), ZoneId.of("Asia/Jerusalem"))
    private val db by lazy { OzerDatabase.inMemory(ApplicationProvider.getApplicationContext()) }
    private val notes by lazy { NotesRepository(db.notes(), clock) }

    @After
    fun close() = db.close()

    private val engine: AssistantEngine by lazy {
        val talk = WikiTalk()
        EngineFactory(
            ApplicationProvider.getApplicationContext<Application>().assets,
            PackStore(File(folder.root, "imported")),
        ).create(
            listOf(
                WikiAnswer(source, talk),
                WikiFact(source, talk),
                WikiNext(talk),
                WikiSave(source, talk, notes),
                player,
                contacts,
                calls,
                calendar,
            ),
            launcher,
            AllCapabilities,
            clock,
        )
    }

    private suspend fun ask(text: String) =
        engine.handle(Request(text, now = LocalDateTime.parse("2026-12-27T20:00"))) as Response.Done

    private suspend fun failed(text: String) =
        (engine.handle(Request(text, now = LocalDateTime.parse("2026-12-27T20:00"))) as Response.Failed).say

    private fun choose() {
        val long = "הסוכר שנוצר משמש את הצמח לגדילה, והחמצן נפלט לאוויר דרך הפיוניות שבעלים. "
        file = ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .article("פוטוסינתזה", "<p>פוטוסינתזה היא תהליך שבו צמח מייצר סוכר.</p><p>${long.repeat(4)}</p>")
            .article("כלורופיל", "<p>${long.repeat(6)}</p>")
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
    fun `something interesting is an article to read, and then another`() = runTest {
        assertEquals("פתחתי חיפוש ברשת.", ask("ספר לי משהו מעניין").say)
        choose()
        val answer = ask("תספרי לי עובדה מעניינת")
        assertTrue(answer.say, answer.say.startsWith("כלורופיל, מתוך ויקיפדיה."))
        assertEquals(listOf("המשך", "משהו אחר"), answer.followUps.map { it.label })
        assertTrue(ask("המשך").say.startsWith("כלורופיל, המשך."))
        assertEquals(listOf<String?>("עובדה מעניינת"), searched)
    }

    @Test
    fun `who someone is comes from the contacts, and from the file when they are not there`() = runTest {
        val nobody = "לא מצאתי את פוטוסינתזה באנשי הקשר."
        assertTrue(failed("מי זה פוטוסינתזה").startsWith(nobody))
        choose()
        val answer = ask("מי זה פוטוסינתזה")
        assertTrue(answer.say, answer.say.startsWith("פוטוסינתזה, מתוך ויקיפדיה."))
        assertEquals(listOf("המשך"), answer.followUps.map { it.label })
        val which = ask("מי זה תות")
        assertEquals(listOf("תות (סדרה)", "תות (פרי)"), which.rows.map { it.title })
        assertTrue(failed("מי זה אלון").startsWith("לא מצאתי את אלון באנשי הקשר."))
        contact = "פוטוסינתזה לוי"
        val card = ask("מי זה פוטוסינתזה")
        assertEquals("פוטוסינתזה לוי: נייד 050-123-4567.", card.say.trim())
        assertEquals(listOf("להתקשר", "לשלוח הודעה"), card.followUps.map { it.label })
        assertEquals(emptyList<Any?>(), searched + played)
    }

    @Test
    fun `the day of somebody known is in the file when it is not in the calendar`() = runTest {
        val asked = "מתי היארצייט של דוד לוי"
        val missing = "לא מצאתי ביומן \"יארצייט של דוד לוי\"."
        assertEquals(missing, ask(asked).say)
        val box = "<tr><th>פטירה</th><td>13 בדצמבר 1904, ה' בטבת ה'תרס\"ה, צפת</td></tr>"
        file = ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .article("דוד לוי", "<table class='infobox'>$box</table><p>דוד לוי היה צייר.</p>")
            .writeTo(folder.newFile("people.zim"))
        val day = "תאריך הפטירה של דוד לוי, מתוך ויקיפדיה.\n13 בדצמבר 1904, ה' בטבת ה'תרס\"ה."
        assertEquals("$missing\n$day", ask(asked).say)
        assertEquals("לא מצאתי ביומן \"אזכרה של סבא\".", ask("מתי האזכרה של סבא").say)
        event = "יארצייט של דוד לוי: מחר"
        assertEquals("יארצייט של דוד לוי: מחר", ask(asked).say)
        assertEquals(emptyList<String?>(), searched)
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
    fun `one fact of an article is said, and then the article is read from its start`() = runTest {
        assertEquals("פתחתי חיפוש ברשת.", ask("מה בירת צרפת").say)
        assertEquals(listOf<String?>("עיר הבירה של צרפת"), searched)
        file = ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .article(
                "דוד לוי",
                "<table class='infobox'><tr><th>לידה</th><td>3 במרץ 1950<br>צפת, ישראל</td></tr></table><p>דוד לוי הוא צייר.</p>",
            )
            .article(
                "מלחמת ששת הימים",
                "<table class='infobox'><tr><th>תאריכים</th><td>5–10 ביוני 1967</td></tr></table><p>מלחמה.</p>",
            )
            .article("המהפכה הצרפתית", "<p>המהפכה הצרפתית התחוללה בין 1789 ל-1799. היא שינתה את אירופה.</p>")
            .writeTo(folder.newFile("people.zim"))
        val born = ask("איפה נולד דוד לוי")
        assertEquals("מקום הלידה של דוד לוי, מתוך ויקיפדיה.\nצפת, ישראל.", born.say)
        assertEquals(listOf("עוד על זה", "לחפש ברשת"), born.followUps.map { it.label })
        assertEquals("לחפש בגוגל מקום הלידה של דוד לוי", born.followUps[1].text)
        assertEquals("הגיל של דוד לוי, מתוך ויקיפדיה.\n76.", ask("בן כמה דוד לוי היום").say)
        assertEquals("דוד לוי.\nדוד לוי הוא צייר.", ask("עוד על זה").say)
        assertEquals("בערך שבקובץ לא מצאתי את מקום הקבורה של דוד לוי.", ask("איפה קבור דוד לוי").say)
        assertEquals("מקום הלידה של דוד לוי, מתוך ויקיפדיה.\nצפת, ישראל.", ask("איפה דוד לוי נולד").say)
        assertEquals(
            "התאריכים של מלחמת ששת הימים, מתוך ויקיפדיה.\n5–10 ביוני 1967.",
            ask("מתי הייתה מלחמת ששת הימים").say,
        )
        assertEquals(
            "המהפכה הצרפתית, מתוך ויקיפדיה.\nהמהפכה הצרפתית התחוללה בין 1789 ל-1799.",
            ask("מתי הייתה המהפכה הצרפתית").say,
        )
        assertEquals(1, searched.size)
    }

    @Test
    fun `a film is asked of, and not a ship of the same name, and a tap on one of a few is understood`() = runTest {
        fun film(by: String) = "<table class='infobox'><tr><th>בימוי</th><td>$by</td></tr></table><p>סרט.</p>"
        file = ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .article("ספינה", "<p>ספינה היא כלי שיט.</p>")
            .article("ספינה (סרט)", film("דוד לוי"))
            .article("מגדל (סרט, 1950)", film("דנה כהן"))
            .article("מגדל (סרט, 1997)", film("רון לוי"))
            .writeTo(folder.newFile("films.zim"))
        assertEquals("הבמאי או הבמאית של ספינה (סרט), מתוך ויקיפדיה.\nדוד לוי.", ask("מי ביים את ספינה").say)
        assertEquals("לאיזו משמעות של מגדל הכוונה? מגדל (סרט, 1950) ומגדל (סרט, 1997).", ask("מי ביים את מגדל").say)
        assertEquals(
            "הבמאי או הבמאית של מגדל (סרט, 1997), מתוך ויקיפדיה.\nרון לוי.",
            ask("הבמאי או הבמאית של מגדל (סרט, 1997)").say,
        )
        assertEquals("בערך שבקובץ לא מצאתי את השחקנים של ספינה.", ask("מי שיחק בספינה").say)
    }

    @Test
    fun `who has a role is said with the month that the file is of`() = runTest {
        fun state(vararg rows: Pair<String, String>) = "<table class='infobox'>" +
            rows.joinToString("") { (name, said) -> "<tr><th>$name</th><td>$said</td></tr>" } + "</table><p>מדינה.</p>"
        file = ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .metadata("Date", "2026-10-31")
            .article("לוביה", state("ראש המדינה" to "מלך לוביה", "מלך לוביה" to "דוד השלישי"))
            .article(
                "ישראל",
                state(
                    "ראש המדינה" to "נשיא המדינה",
                    "נשיא המדינה" to "דנה כהן",
                    "ראש הרשות המבצעת" to "ראש הממשלה",
                    "ראש הממשלה" to "רון לוי",
                ),
            )
            .writeTo(folder.newFile("states.zim"))
        assertEquals(
            "ראש המדינה של לוביה, מתוך ויקיפדיה.\nמלך לוביה: דוד השלישי, נכון לאוקטובר 2026.",
            ask("מי הנשיא של לוביה").say,
        )
        assertEquals("בערך שבקובץ לא מצאתי את ראש הממשלה של לוביה.", ask("מי ראש ממשלת לוביה").say)
        assertEquals(
            "ראש הממשלה של ישראל, מתוך ויקיפדיה.\nראש הממשלה: רון לוי, נכון לאוקטובר 2026.",
            ask("מי ראש הממשלה").say,
        )
    }

    @Test
    fun `every fact can be asked by its label, as the row of a meaning asks it`() = runTest {
        choose()
        Fact.entries.forEach { fact ->
            assertEquals("$fact", "לאיזו משמעות של תות הכוונה? תות (סדרה) ותות (פרי).", ask("${fact.label} של תות").say)
        }
    }

    private suspend fun written() = notes.notes.first().map { it.title to it.body }

    @Test
    fun `what was just read of an article is saved in a note, with nothing asked`() = runTest {
        choose()
        val first = ask("מה זה פוטוסינתזה").say.substringAfter("\n")
        val second = ask("המשך").say.substringAfter("\n")
        val saved = ask("תשמור את התשובה מוויקיפדיה על הערך פוטוסינתזה בפתקים")
        assertEquals("שמרתי בפתק \"פוטוסינתזה\" את מה שקראתי, מתוך ויקיפדיה.", saved.say)
        assertEquals(listOf("פוטוסינתזה" to "$first\n$second\nמתוך ויקיפדיה"), written())
        assertEquals(emptyList<Any?>(), searched + played)
    }

    @Test
    fun `an article that was not asked of is looked up and saved`() = runTest {
        val none = ask("תשמור את הערך כלורופיל מוויקיפדיה בפתקים")
        assertEquals("כדי לשמור ערך בוחרים קובץ של ויקיפדיה בהגדרות.", none.say)
        choose()
        ask("מה זה פוטוסינתזה")
        val saved = ask("תשמור את הערך כלורופיל מוויקיפדיה בפתקים")
        assertEquals("שמרתי בפתק \"כלורופיל\" את תחילת הערך, מתוך ויקיפדיה.", saved.say)
        val (title, body) = written().single()
        assertEquals("כלורופיל", title)
        assertTrue(body, body.startsWith("הסוכר שנוצר") && body.endsWith("\nמתוך ויקיפדיה"))
        assertEquals("אין ערך על \"הרצל\" בוויקיפדיה שבטלפון.", ask("תשמור את הערך הרצל בפתק").say)
        assertEquals("that wrote nothing", 1, written().size)
    }

    @Test
    fun `the one that is read is the one that is meant, and else it is asked which`() = runTest {
        choose()
        assertTrue(ask("תשמור את הערך הזה בפתק").say.startsWith("עוד לא קראתי ערך."))
        val which = ask("תשמור את הערך תות בפתק")
        assertEquals("לאיזו משמעות של תות הכוונה? תות (סדרה) ותות (פרי).", which.say)
        assertEquals("שמרתי בפתק \"תות (פרי)\" את תחילת הערך, מתוך ויקיפדיה.", ask(which.rows[1].request!!).say)
        ask("מה זה תות (סדרה)")
        assertEquals("שמרתי בפתק \"תות (סדרה)\" את מה שקראתי, מתוך ויקיפדיה.", ask("תשמור את הערך תות בפתק").say)
        ask("תשמרו את הערך הזה בפתק")
        assertEquals(listOf("תות (סדרה)", "תות (סדרה)", "תות (פרי)"), written().map { it.first }.sorted())
    }

    @Test
    fun `of a fact, the note says it and how the article opens`() = runTest {
        file = ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .article(
                "דוד לוי",
                "<table class='infobox'><tr><th>לידה</th><td>3 במרץ 1950<br>צפת, ישראל</td></tr></table><p>דוד לוי הוא צייר.</p>",
            )
            .writeTo(folder.newFile("people.zim"))
        ask("איפה נולד דוד לוי")
        ask("תשמור את התשובה מוויקיפדיה על דוד לוי בפתק")
        val said = "מקום הלידה של דוד לוי: צפת, ישראל.\nדוד לוי הוא צייר.\nמתוך ויקיפדיה"
        assertEquals(listOf("דוד לוי" to said), written())
    }

    @Test
    fun `with no article open, going on is for the player`() = runTest {
        choose()
        for (more in listOf("מה עוד", "ספר לי עוד")) {
            val none = engine.handle(Request(more, now = LocalDateTime.parse("2026-12-27T20:00")))
            assertEquals(
                "אין מה להמשיך. אפשר לשאול למשל \"מה זה פוטוסינתזה\".",
                (none as Response.Failed).say,
            )
        }
        assertEquals(emptyList<Any?>(), played)
        assertEquals("המשכתי לנגן.", ask("תמשיך").say)
        assertEquals(listOf<Any?>("play"), played)
    }
}
