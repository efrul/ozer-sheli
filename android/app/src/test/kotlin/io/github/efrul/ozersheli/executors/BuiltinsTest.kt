package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.HebrewYearlyDates
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.data.repo.HistoryRepository
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.events.DayPlans
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.platform.Unattended
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class BuiltinsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    // Wednesday 2026-12-16 12:00 in Israel.
    private val clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), zone)
    private val now = LocalDateTime.now(clock)
    private lateinit var db: OzerDatabase

    private class FakeAlarms : ReminderAlarms {
        val scheduled = mutableListOf<Reminder>()
        val cancelled = mutableListOf<Long>()
        val closed = mutableListOf<Long>()
        var shown: Pair<Long, Instant>? = null

        override fun schedule(reminder: Reminder) {
            scheduled += reminder
        }

        override fun cancel(id: Long) {
            cancelled += id
        }

        override fun close(id: Long) {
            closed += id
        }

        override fun shown() = shown
    }

    private fun trash(notes: NotesRepository) =
        NoteTrash(notes, RemindersRepository(db.reminders(), clock), FakeAlarms())

    private fun rows(vararg texts: String) = texts.map { NoteItem(noteId = 0, text = it) }

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `notes create saves the text and undo deletes it`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val result = NotesCreate(notes).invoke(mapOf("text" to "לקנות פרחים לשבת"), BuiltinContext(now))
        assertTrue(result.ok)
        assertEquals("לקנות פרחים לשבת", notes.notes.first().single().body)
        result.undo!!.invoke()
        assertTrue(notes.notes.first().isEmpty())

        assertFalse(NotesCreate(notes).invoke(emptyMap(), BuiltinContext(now)).ok)
    }

    @Test
    fun `the words before a colon are the title of a new note`() = runTest {
        assertEquals("קוד הכניסה" to "4821", titled("קוד הכניסה: 4821"))
        assertEquals("רשימת אורחים" to "דנה\nיואב", titled("רשימת אורחים:\nדנה\nיואב"))
        // A time is no title, nor a sentence with a colon near its end.
        assertEquals("" to "התור ב-08:30 אצל הרופא", titled("התור ב-08:30 אצל הרופא"))
        val long = "לדבר עם המתווך על הדירה שראינו ביום שלישי: היא יקרה"
        assertEquals("" to long, titled(long))

        val notes = NotesRepository(db.notes(), clock)
        val made = NotesCreate(notes).invoke(mapOf("text" to "קוד הכניסה: 4821"), BuiltinContext(now))
        assertEquals("קוד הכניסה", made.data["title"])
        val note = notes.notes.first().single()
        assertEquals("קוד הכניסה" to "4821", note.title to note.body)
        // A title that was given stays, colon or not.
        val given = mapOf("title" to "שער", "body" to "קוד: 12")
        assertEquals("קוד: 12", NotesCreate(notes).invoke(given, BuiltinContext(now)).data["text"])
    }

    @Test
    fun `what was asked before, the last one, of a day or by a word`() = runTest {
        var at = now.minusDays(1)
        val ticking = object : java.time.Clock() {
            override fun getZone(): java.time.ZoneId = java.time.ZoneId.systemDefault()

            override fun withZone(zone: java.time.ZoneId) = this

            override fun instant(): java.time.Instant = at.atZone(zone).toInstant()
        }
        val history = HistoryRepository(db.history(), ticking)
        val last = HistoryLast(history) { true }
        suspend fun ask(vararg args: Pair<String, Any?>) = last.invoke(mapOf(*args), BuiltinContext(now)).data
        assertEquals("עוד אין בקשות קודמות.", ask()["text"])
        assertEquals(
            "ההיסטוריה כבויה בהגדרות, ולכן הבקשות לא נשמרות.",
            HistoryLast(history) { false }.invoke(emptyMap(), BuiltinContext(now)).data["text"],
        )

        history.record("איפה יש פיצה", "text", "done", say = "מצאתי שלוש פיצריות")
        history.record("כמה סוללה יש לי", "text", "done", say = "הסוללה ב-80%.")
        at = now.minusMinutes(5)
        history.record("מה השעה", "text", "done", say = "השעה 11:55.")
        history.record("מה ביקשתי קודם", "text", "done", toolId = "history.find", say = "…")

        val time = "היום ב-%02d:%02d".format(at.hour, at.minute)
        assertEquals("ביקשתם $time: \"מה השעה\". עניתי: השעה 11:55.", ask("query" to "", "date" to "")["text"])
        val yesterday = ask("date" to now.toLocalDate().minusDays(1).toString())
        assertEquals("2 בקשות אתמול. האחרונה: \"כמה סוללה יש לי\".", yesterday["text"])
        assertEquals(
            listOf("כמה סוללה יש לי", "איפה יש פיצה"),
            (yesterday["items"] as List<*>).map {
                (it as Map<*, *>)["text"]
            },
        )
        assertEquals("by a word of the answer", 1, ask("query" to "פיצריות")["count"])
        assertEquals("לא מצאתי בקשה קודמת על מטוס.", ask("query" to "מטוס")["text"])
    }

    @Test
    fun `notes search finds by a word, and without one lists every note`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val search = NotesSearch(notes)
        assertEquals("אין עדיין פתקים.", search.invoke(emptyMap(), BuiltinContext(now)).data["summary"])
        listOf("הקוד של הדלת 4521", "לקנות מתנה לדנה", "החניה בקומה 2", "לבדוק את המזגן").forEach {
            NotesCreate(notes).invoke(mapOf("text" to it), BuiltinContext(now))
        }

        val found = search.invoke(mapOf("query" to "המזגן"), BuiltinContext(now))
        assertEquals(1, found.data["count"])
        assertEquals("מצאתי פתק אחד: לבדוק את המזגן", found.data["summary"])
        assertFalse(search.invoke(mapOf("query" to "ביטוח"), BuiltinContext(now)).data.containsKey("summary"))

        // "הצג את הפתקים": the tool passes an empty query.
        val all = search.invoke(mapOf("query" to ""), BuiltinContext(now))
        assertTrue(all.ok)
        assertEquals(4, all.data["count"])
        val summary = all.data["summary"].toString()
        assertTrue(summary, summary.startsWith("יש 4 פתקים. האחרונים: "))
    }

    @Test
    fun `notes read says the last note, or the one that is named`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val read = NotesRead(notes)
        assertFalse(read.invoke(emptyMap(), BuiltinContext(now)).ok)
        notes.create(title = "אריזה", body = "", rows = rows("מטען", "כובע"))
        notes.create(title = "רעיונות", body = "טיול לכנרת")
        // A list is no note to whoever asks for "the last note", and is one by its name.
        notes.create(title = "קניות", body = "", rows = rows("חלב"))
        suspend fun said(vararg args: Pair<String, String>) =
            read.invoke(mapOf(*args), BuiltinContext(now)).data["summary"]
        assertEquals("רעיונות: טיול לכנרת", said())
        assertEquals("רעיונות: טיול לכנרת", said("note" to "האחרון"))
        assertEquals("אריזה: מטען וכובע", said("note" to "אריזה"))
        assertFalse(read.invoke(mapOf("note" to "ביטוח"), BuiltinContext(now)).ok)
        // A long one stops at the end of a word, and says that there is more.
        notes.create(title = "", body = "מילה ".repeat(300).trim())
        val long = read.invoke(emptyMap(), BuiltinContext(now)).data
        assertEquals(true, long["more"])
        assertTrue(long["summary"].toString().endsWith("מילה…"))
    }

    @Test
    fun `a checklist without a title goes by its first row`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        notes.create(title = "", body = "", rows = rows("לקחת את המזגן לתיקון", "להזמין טכנאי"))
        suspend fun summary(vararg args: Pair<String, String>) =
            NotesSearch(notes).invoke(mapOf(*args), BuiltinContext(now)).data["summary"]
        assertEquals("מצאתי פתק אחד: לקחת את המזגן לתיקון", summary("query" to "המזגן"))
        // A long line stops at the end of a word.
        notes.create(title = "", body = "הרופא אמר לקחת את התרופה פעמיים ביום אחרי האוכל")
        assertEquals(
            "מצאתי 2 פתקים: הרופא אמר לקחת את התרופה פעמיים ביום… ולקחת את המזגן לתיקון",
            summary("query" to "לקחת"),
        )
        // The lists are asked for as lists.
        assertEquals("יש פתק אחד: הרופא אמר לקחת את התרופה פעמיים ביום…", summary())
    }

    @Test
    fun `notes delete removes the note it names and undo brings it back`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        listOf("החניה בקומה מינוס 2", "לקנות מתנה לדנה").forEach {
            NotesCreate(notes).invoke(mapOf("text" to it), BuiltinContext(now))
        }
        val deleted = NotesDelete(notes, trash(notes)).invoke(mapOf("note" to "החניה"), BuiltinContext(now))
        assertTrue(deleted.ok)
        assertEquals("החניה בקומה מינוס 2", deleted.data["text"])
        assertEquals(listOf("לקנות מתנה לדנה"), notes.notes.first().map { it.body })
        deleted.undo!!.invoke()
        assertEquals(2, notes.notes.first().size)

        assertFalse(NotesDelete(notes, trash(notes)).invoke(mapOf("note" to "ביטוח"), BuiltinContext(now)).ok)
        assertFalse(NotesDelete(notes, trash(notes)).invoke(emptyMap(), BuiltinContext(now)).ok)
        assertEquals(2, notes.notes.first().size)
    }

    @Test
    fun `lists add splits items, creates the list, and undo removes what it made`() = runTest {
        val lists = ListsRepository(db, clock)
        val add = ListsAdd(lists)
        val first = add.invoke(mapOf("list" to "רשימת הקניות", "items" to "חלב, ביצים ולחם"), BuiltinContext(now))
        assertTrue(first.ok)
        assertEquals(true, first.data["created"])
        assertEquals(listOf("חלב", "ביצים", "לחם"), first.data["items"])
        val list = lists.findList("קניות")
        assertNotNull(list)

        val second = add.invoke(mapOf("list" to "קניות", "items" to "קפה"), BuiltinContext(now))
        assertEquals(false, second.data["created"])
        assertEquals(4, lists.get(list!!.id)!!.items.size)
        second.undo!!.invoke()
        assertEquals(3, lists.get(list.id)!!.items.size)

        val shown = ListsShow(lists).invoke(mapOf("list" to "קניות"), BuiltinContext(now))
        assertEquals("ברשימת קניות: חלב, ביצים ולחם", shown.data["summary"])
        first.undo!!.invoke()
        assertEquals(null, lists.findList("קניות"))
    }

    /** "הרשימה ריקה" was said of all three, also of a list whose items were all bought. */
    @Test
    fun `a list with all checked, an empty one and one there is not are told apart`() = runTest {
        val lists = ListsRepository(db, clock)
        ListsAdd(lists).invoke(mapOf("list" to "סלט", "items" to "2 חסה, מלפפון"), BuiltinContext(now))
        lists.setDone(lists.get(lists.findList("סלט")!!.id)!!.items, done = true)
        lists.createList("טיול")
        suspend fun read(list: String) = ListsShow(lists).invoke(mapOf("list" to list), BuiltinContext(now)).data
        assertEquals("ברשימת סלט הכול כבר מסומן: 2 חסה ומלפפון", read("סלט")["summary"])
        assertEquals(0, read("סלט")["count"])
        assertEquals("רשימת טיול ריקה", read("טיול")["summary"])
        assertEquals("לא מצאתי רשימה בשם כביסה", read("הכביסה")["summary"])
    }

    /** A note with check boxes is a list, whoever made it. */
    @Test
    fun `the rows of a note are read as a list`() = runTest {
        val note = NotesRepository(db.notes(), clock).create("לבית הספר", "")
        val lists = ListsRepository(db, clock)
        db.notes().update(note.copy(checklist = true))
        lists.addItems(note.id, listOf("מחברות", "עטים"))
        val shown = ListsShow(lists).invoke(mapOf("list" to "לבית הספר"), BuiltinContext(now)).data
        assertEquals("ברשימת לבית הספר: מחברות ועטים", shown["summary"])
    }

    @Test
    fun `a list said by its name alone goes before the usual one`() = runTest {
        val lists = ListsRepository(db, clock)
        lists.createList("סידורים")
        val args = mapOf("list" to "קניות", "to" to "הסידורים", "items" to "לקנות מתנה")
        assertEquals("סידורים", ListsAdd(lists).invoke(args, BuiltinContext(now)).data["list"])
        val shown = ListsShow(lists).invoke(mapOf("list" to "קניות", "to" to "סידורים"), BuiltinContext(now))
        assertEquals(listOf("לקנות מתנה"), shown.data["items"])
        // Without one, the list is as it was.
        val usual = ListsAdd(lists).invoke(args + ("to" to ""), BuiltinContext(now))
        assertEquals("קניות", usual.data["list"])
    }

    @Test
    fun `a new list is one of that very name, with what was said after a colon`() = runTest {
        val lists = ListsRepository(db, clock)
        lists.createList("סידורים")
        val create = ListsCreate(lists)
        val made = create.invoke(mapOf("name" to "סידורים לחג: יין, חלות"), BuiltinContext(now))
        assertEquals("סידורים לחג", made.data["list"])
        assertEquals(true, made.data["created"])
        assertEquals("פתחתי רשימה: סידורים לחג. הוספתי: יין וחלות.", made.data["text"])
        val again = create.invoke(mapOf("name" to "הסידורים"), BuiltinContext(now))
        assertEquals(false, again.data["created"])
        assertEquals(2, lists.allLists().size)
        made.undo!!.invoke()
        assertEquals(listOf("סידורים"), lists.allLists().map { it.name })
    }

    @Test
    fun `a line is added to the note written last`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create("רעיונות", "טיול")
        val append = NotesAppend(notes, ListsRepository(db, clock))
        val added = append.invoke(mapOf("note" to "האחרון", "text" to "סדנת קדרות"), BuiltinContext(now))
        assertEquals("רעיונות", added.data["title"])
        assertEquals("טיול\nסדנת קדרות", notes.get(note.id)!!.body)
        assertFalse(append.invoke(mapOf("note" to "אופניים", "text" to "גלגל"), BuiltinContext(now)).ok)
    }

    @Test
    fun `lists keep the quantity said with an item and say it first`() = runTest {
        // The design review, D39: the list shows "×2" at the side of "חלב", and the answers say "2 חלב".
        val lists = ListsRepository(db, clock)
        val items = "2 חלב, קילו וחצי עגבניות ו-10 פיתות"
        val added = ListsAdd(lists).invoke(mapOf("items" to items), BuiltinContext(now))
        assertEquals(listOf("2 חלב", "קילו וחצי עגבניות", "10 פיתות"), added.data["items"])
        val list = lists.findList("קניות")!!
        val stored = lists.get(list.id)!!.sortedItems
        assertEquals(listOf("חלב", "עגבניות", "פיתות"), stored.map { it.text })
        assertEquals(listOf("×2", "1.5 ק״ג", "10"), stored.map { it.quantity })

        val shown = ListsShow(lists).invoke(mapOf("list" to "קניות"), BuiltinContext(now))
        assertEquals("ברשימת קניות: 2 חלב, קילו וחצי עגבניות ו-10 פיתות", shown.data["summary"])
        val removed = ListsRemove(lists).invoke(mapOf("list" to "קניות", "item" to "2 חלב"), BuiltinContext(now))
        assertEquals(listOf("2 חלב"), removed.data["removed"])
        assertEquals(listOf("עגבניות", "פיתות"), lists.get(list.id)!!.sortedItems.map { it.text })
    }

    @Test
    fun `which lists there are, and whether an item is in one`() = runTest {
        val lists = ListsRepository(db, clock)
        assertEquals("אין עדיין רשימות.", ListsAll(lists).invoke(emptyMap(), BuiltinContext(now)).data["text"])
        ListsAdd(lists).invoke(mapOf("items" to "2 חלב ולחם"), BuiltinContext(now))
        ListsAdd(lists).invoke(mapOf("list" to "סידורים", "items" to "דואר"), BuiltinContext(now))
        lists.setDone(lists.findItems(lists.findList("קניות")!!.id, "לחם"), done = true)
        val all = ListsAll(lists).invoke(emptyMap(), BuiltinContext(now)).data
        assertEquals("יש 2 רשימות: קניות וסידורים.", all["text"])
        assertEquals(
            listOf("קניות" to "פריט אחד", "סידורים" to "פריט אחד"),
            (all["items"] as List<*>).map { row -> (row as Map<*, *>).let { it["name"] to it["detail"] } },
        )

        suspend fun has(item: String) =
            ListsHas(lists).invoke(mapOf("list" to "הקניות", "item" to item), BuiltinContext(now)).data["text"]
        assertEquals("כן, ברשימת קניות: 2 חלב.", has("חלב"))
        assertEquals("ברשימת קניות, וכבר סומן: לחם.", has("לחם"))
        assertEquals("לא מצאתי ברשימת קניות: קפה.", has("קפה"))
    }

    @Test
    fun `a list is cleaned, emptied, renamed and deleted, only by its very name, and undo brings it back`() = runTest {
        val lists = ListsRepository(db, clock)
        ListsAdd(lists).invoke(mapOf("items" to "חלב, לחם"), BuiltinContext(now))
        val id = lists.findList("קניות")!!.id

        suspend fun items() = lists.get(id)?.sortedItems?.map { it.text }

        suspend fun change(vararg args: Pair<String, Any?>) =
            ListsChange(lists, trash(NotesRepository(db.notes(), clock))).invoke(mapOf(*args), BuiltinContext(now))
        lists.setDone(lists.findItems(id, "לחם"), done = true)
        val cleaned = ListsClearDone(lists).invoke(mapOf("list" to "קניות"), BuiltinContext(now))
        assertEquals("הורדתי מרשימת קניות פריט אחד שסומן.", cleaned.data["text"])
        assertEquals(listOf("חלב"), items())
        cleaned.undo!!()

        val emptied = change("do" to "empty", "list" to "הקניות")
        assertEquals(emptyList<String>(), items())
        emptied.undo!!()
        val renamed = change("do" to "rename", "list" to "קניות", "name" to "סופר")
        assertEquals("השם של רשימת קניות הוא עכשיו סופר.", renamed.data["text"])
        renamed.undo!!()
        val called = change("do" to "rename", "list" to "קניות", "name" to "רשימת סופר")
        assertEquals("סופר", lists.allLists().single().name)
        called.undo!!()

        assertFalse("a name that starts like it", change("do" to "delete", "list" to "קניות לחג").ok)
        val deleted = change("do" to "delete", "list" to "רשימת הקניות")
        assertTrue(lists.allLists().isEmpty())
        assertEquals("it is in the trash", listOf(id), db.notes().observeTrashed().first().map { it.id })
        deleted.undo!!()
        assertEquals(listOf("חלב", "לחם"), items())
        assertEquals("קניות", lists.allLists().single().name)
    }

    @Test
    fun `an item moves to another list, from whichever has it`() = runTest {
        val lists = ListsRepository(db, clock)
        ListsAdd(lists).invoke(mapOf("items" to "2 חלב, נורות"), BuiltinContext(now))
        val moved = ListsMove(
            lists,
        ).invoke(mapOf("item" to "הנורות", "list" to "", "to" to "הבית"), BuiltinContext(now))
        assertEquals("העברתי לרשימת בית: נורות.", moved.data["text"])
        assertEquals(listOf("נורות"), lists.get(lists.findList("בית")!!.id)!!.sortedItems.map { it.text })
        moved.undo!!()
        assertEquals(listOf("קניות"), lists.allLists().map { it.name })
        assertEquals(listOf("חלב", "נורות"), lists.get(lists.findList("קניות")!!.id)!!.sortedItems.map { it.text })
        assertFalse(ListsMove(lists).invoke(mapOf("item" to "קפה", "to" to "בית"), BuiltinContext(now)).ok)
    }

    /** There were lists, and there were notes with check boxes that no request about lists knew. */
    @Test
    fun `a list that was made in a note is one of the lists`() = runTest {
        val lists = ListsRepository(db, clock)
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create("ציוד לטיול", "", rows = rows("אוהל", "פנס"))
        notes.create("ציוד", "רק טקסט")
        val at = BuiltinContext(now)
        val added = ListsAdd(lists).invoke(mapOf("list" to "ציוד לטיול", "items" to "2 שמיכות ומים"), at)
        assertEquals(false, added.data["created"])
        assertEquals(listOf("אוהל", "פנס", "שמיכות", "מים"), notes.items(note.id).map { it.text })
        assertEquals("יש רשימה אחת: ציוד לטיול.", ListsAll(lists).invoke(emptyMap(), at).data["text"])
        val removed = ListsRemove(lists).invoke(mapOf("list" to "ציוד לטיול", "item" to "פנס"), at)
        assertEquals(listOf("פנס"), removed.data["removed"])
        // And a list that was made as a list is found as a note.
        ListsAdd(lists).invoke(mapOf("list" to "מתנות", "items" to "ספר"), at)
        val said = NotesAppend(notes, lists).invoke(mapOf("note" to "מתנות", "text" to "פאזל"), at)
        assertTrue(said.ok)
        assertEquals(listOf("ספר", "פאזל"), lists.get(lists.findExactly("מתנות")!!.id)!!.sortedItems.map { it.text })
    }

    @Test
    fun `undo keeps a new list that got other items since`() = runTest {
        val lists = ListsRepository(db, clock)
        val at = BuiltinContext(now)
        ListsAdd(lists).invoke(mapOf("items" to "אוהל"), at)
        val undos = listOf(
            "טיול" to ListsMove(lists).invoke(mapOf("item" to "אוהל", "to" to "טיול"), at).undo!!,
            "חג" to ListsCreate(lists).invoke(mapOf("name" to "חג: יין"), at).undo!!,
            "בית" to ListsAdd(lists).invoke(mapOf("list" to "בית", "items" to "נורות"), at).undo!!,
        )
        for ((name, undo) in undos) {
            val id = lists.findExactly(name)!!.id
            lists.addItems(id, listOf("מפה"))
            undo()
            assertEquals(name, listOf("מפה"), lists.get(id)?.items?.map { it.text })
        }
        assertEquals(listOf("אוהל"), lists.get(lists.findExactly("קניות")!!.id)!!.items.map { it.text })
    }

    @Test
    fun `an item moves to a new list whose name starts like the one it is in`() = runTest {
        val lists = ListsRepository(db, clock)
        ListsAdd(lists).invoke(mapOf("items" to "חלב"), BuiltinContext(now))
        val moved = ListsMove(lists).invoke(mapOf("item" to "חלב", "to" to "קניות לחג"), BuiltinContext(now))
        assertEquals("העברתי לרשימת קניות לחג: חלב.", moved.data["text"])
        assertEquals(setOf("קניות", "קניות לחג"), lists.allLists().map { it.name }.toSet())
        moved.undo!!()
        val left = lists.allLists().single()
        assertEquals("קניות", left.name)
        assertEquals(listOf("חלב"), lists.get(left.id)!!.items.map { it.text })

        // A part of the name still finds the list that there is.
        val errands = lists.createList("סידורים לבית")
        ListsMove(lists).invoke(mapOf("item" to "חלב", "to" to "סידורים"), BuiltinContext(now))
        assertEquals(listOf("חלב"), lists.get(errands.id)!!.items.map { it.text })
    }

    @Test
    fun `the last note is the one written last, not one that says last (U68)`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        listOf("השיר האחרון בהופעה", "קוד לשער 4512").forEach {
            NotesCreate(notes).invoke(mapOf("text" to it), BuiltinContext(now))
        }
        val deleted = NotesDelete(notes, trash(notes)).invoke(mapOf("note" to "האחרון"), BuiltinContext(now))
        assertEquals("קוד לשער 4512", deleted.data["text"])
        assertEquals(listOf("השיר האחרון בהופעה"), notes.notes.first().map { it.body })
        assertFalse(saysLast("השיר האחרון"))
        assertTrue(saysLast("הפתק האחרון"))
    }

    @Test
    fun `an item said with the verb of buying is still found (U67)`() = runTest {
        val lists = ListsRepository(db, clock)
        ListsAdd(lists).invoke(mapOf("items" to "ביצים, חלב 3% ולחם"), BuiltinContext(now))
        val removed = ListsRemove(lists).invoke(mapOf("list" to "קניות", "item" to "לקנות ביצים"), BuiltinContext(now))
        assertTrue(removed.ok)
        assertEquals(listOf("ביצים"), removed.data["removed"])
        assertFalse(
            "a word of the item alone does not name it",
            ListsRemove(lists).invoke(mapOf("list" to "קניות", "item" to "לקנות שוקולד"), BuiltinContext(now)).ok,
        )
        assertEquals(listOf("חלב 3%", "לחם"), lists.get(lists.findList("קניות")!!.id)!!.sortedItems.map { it.text })
    }

    @Test
    fun `a deleted note goes to the trash with its reminder, and undo brings back both`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val reminders = RemindersRepository(db.reminders(), clock)
        val note = notes.create("קניות לשבת", "", rows = rows("חלה", "יין"))
        notes.setLabels(note.id, listOf("שבת"))
        val reminder = reminders.create("קניות לשבת", Instant.parse("2026-12-24T08:00:00Z"))
        notes.setReminder(note.id, reminder.id)

        val alarms = FakeAlarms()
        val delete = NotesDelete(notes, NoteTrash(notes, reminders, alarms))
        val deleted = delete.invoke(mapOf("note" to "קניות לשבת"), BuiltinContext(now))
        assertTrue(deleted.ok)
        assertEquals(listOf(note.id), notes.trashed.first().map { it.id })
        assertEquals("what is in the trash does not ring", listOf(reminder.id), alarms.cancelled)
        assertEquals(null, reminders.get(reminder.id))
        assertFalse("it is not found again", delete.invoke(mapOf("note" to "קניות לשבת"), BuiltinContext(now)).ok)

        deleted.undo!!.invoke()
        assertEquals(listOf(note.id), notes.notes.first().map { it.id })
        assertEquals(listOf("חלה", "יין"), notes.items(note.id).map { it.text })
        assertEquals(listOf("שבת"), notes.labels(note.id))
        assertEquals(reminder.id, notes.get(note.id)!!.reminderId)
        assertEquals(listOf(reminder.id), alarms.scheduled.map { it.id })
    }

    @Test
    fun `a line added to a checklist is a row, and undo takes it out`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create("לחופשה", "", rows = rows("מגבת"))
        val added = NotesAppend(
            notes,
            ListsRepository(db, clock),
        ).invoke(mapOf("note" to "לחופשה", "text" to "כובע"), BuiltinContext(now))
        assertTrue(added.ok)
        assertEquals(listOf("מגבת", "כובע"), notes.items(note.id).map { it.text })
        added.undo!!.invoke()
        assertEquals(listOf("מגבת"), notes.items(note.id).map { it.text })
    }

    @Test
    fun `a dry run changes nothing`() = runTest {
        val lists = ListsRepository(db, clock)
        val notes = NotesRepository(db.notes(), clock)
        val dry = BuiltinContext(now, dryRun = true)
        assertTrue(ListsAdd(lists).invoke(mapOf("items" to "חלב"), dry).ok)
        assertTrue(NotesCreate(notes).invoke(mapOf("text" to "בדיקה"), dry).ok)
        assertTrue(lists.allLists().isEmpty())
        assertTrue(notes.notes.first().isEmpty())
    }

    @Test
    fun `reminders create schedules an alarm and refuses times in the past`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val alarms = FakeAlarms()
        val create = RemindersCreate(reminders, alarms) { zone }
        val result = create.invoke(
            mapOf("text" to "לקנות חלב", "when" to "2026-12-17T08:00:00", "repeat" to "weekdays"),
            BuiltinContext(now),
        )
        assertTrue(result.error, result.ok)
        val saved = reminders.pending.first().single()
        assertEquals(ReminderRepeat.WEEKDAYS, saved.repeat)
        assertEquals(Instant.parse("2026-12-17T06:00:00Z").toEpochMilli(), saved.triggerAt)
        assertEquals(listOf(saved.id), alarms.scheduled.map { it.id })

        result.undo!!.invoke()
        assertEquals(listOf(saved.id), alarms.cancelled)
        assertTrue(reminders.pending.first().isEmpty())

        val past = create.invoke(mapOf("text" to "מאוחר", "when" to "2026-12-16T09:00:00"), BuiltinContext(now))
        assertFalse(past.ok)
        assertTrue(alarms.scheduled.size == 1)
    }

    @Test
    fun `the reminder of an automation comes instead of its last one, which was not marked done`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val alarms = FakeAlarms()
        val create = RemindersCreate(reminders, alarms) { zone }
        val old = clock.instant().minusSeconds(3600)
        val last = reminders.create("לשתות מים", old, ReminderRepeat.NONE)
        reminders.create("לקנות חלב", old, ReminderRepeat.NONE)
        val water = mapOf("text" to "לשתות מים", "when" to now.toString())
        withContext(Unattended("כל שעה")) { create.invoke(water, BuiltinContext(now)) }
        assertEquals(listOf("לקנות חלב", "לשתות מים"), reminders.pending.first().map { it.text }.sorted())
        assertEquals("its notification goes with it", listOf(last.id), alarms.closed)
        // By hand, both stay.
        create.invoke(water + ("when" to "20:00"), BuiltinContext(now))
        assertEquals(3, reminders.pending.first().size)
    }

    @Test
    fun `an alarm clock of the assistant is a reminder over the whole screen, found by its hour`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val create = RemindersCreate(reminders, FakeAlarms()) { zone }
        for (time in listOf("06:30", "07:00")) {
            create.invoke(mapOf("text" to "שעון מעורר ", "when" to time, "style" to "full"), BuiltinContext(now))
        }
        assertEquals(listOf(AlertStyle.FULL, AlertStyle.FULL), reminders.pending.first().map { it.alertStyle })
        assertFalse(create.invoke(mapOf("text" to "א", "when" to "08:00", "style" to "loud"), BuiltinContext(now)).ok)

        val alarms = FakeAlarms()
        val complete = RemindersComplete(reminders, alarms) { zone }
        val seven = mapOf("text" to "שעון מעורר", "at" to "07:00")
        assertTrue(complete.invoke(seven, BuiltinContext(now)).ok)
        assertEquals("06:30", local(reminders.pending.first().single().triggerAt).substringAfter('T'))
        assertEquals("its alert closes with it", 1, alarms.closed.size)
        assertFalse("there is none at seven any more", complete.invoke(seven, BuiltinContext(now)).ok)
        assertTrue(complete.invoke(mapOf("text" to "שעון מעורר", "at" to null), BuiltinContext(now)).ok)
    }

    @Test
    fun `all the reminders are cancelled, or those of a day, and undo brings them back`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val complete = RemindersComplete(reminders, FakeAlarms()) { zone }
        assertFalse("there are none", complete.invoke(mapOf("all" to true), BuiltinContext(now)).ok)
        reminders.create("לקנות חלב", Instant.parse("2026-12-16T18:00:00Z"))
        reminders.create("לקחת כדור", Instant.parse("2026-12-17T06:00:00Z"), ReminderRepeat.DAILY)
        reminders.create("להתקשר לרונית", Instant.parse("2026-12-17T12:00:00Z"))
        val before = reminders.pending.first()

        val tomorrow = complete.invoke(mapOf("all" to true, "day" to "2026-12-17"), BuiltinContext(now))
        assertEquals("ביטלתי 2 תזכורות של מחר.", tomorrow.data["text"])
        assertEquals(
            "the one of every day comes the day after",
            listOf("לקנות חלב" to "2026-12-16T20:00", "לקחת כדור" to "2026-12-18T08:00"),
            reminders.pending.first().map { it.text to local(it.triggerAt) },
        )
        tomorrow.undo!!.invoke()
        assertEquals(before, reminders.pending.first())

        val all = complete.invoke(mapOf("all" to "true"), BuiltinContext(now))
        assertEquals("ביטלתי 3 תזכורות.", all.data["text"])
        assertEquals(emptyList<Reminder>(), reminders.pending.first())
        all.undo!!.invoke()
        assertEquals(before, reminders.pending.first())
    }

    /** "ביטלתי, מחר ב-16:20" was said of a reminder of every day, and the day after it came again. */
    @Test
    fun `a reminder that repeats is cancelled whole, or one time of it by its day, and the answer says which`() =
        runTest {
            val reminders = RemindersRepository(db.reminders(), clock)
            val alarms = FakeAlarms()
            val complete = RemindersComplete(reminders, alarms) { zone }
            reminders.create("לקנות חלב", Instant.parse("2026-12-16T18:00:00Z"))
            reminders.create("להשקות עציצים", Instant.parse("2026-12-17T14:20:00Z"), ReminderRepeat.DAILY)
            val before = reminders.pending.first()
            suspend fun cancel(vararg args: Pair<String, Any?>) =
                complete.invoke(args.toMap() + ("cancel" to true), BuiltinContext(now))
            suspend fun left() = reminders.pending.first().map { it.text to local(it.triggerAt) }

            val whole = cancel("text" to "להשקות עציצים")
            assertEquals("ביטלתי את התזכורת שחוזרת כל יום ב-16:20: להשקות עציצים.", whole.data["told"])
            assertEquals(listOf("לקנות חלב" to "2026-12-16T20:00"), left())
            whole.undo!!.invoke()
            assertEquals(before, reminders.pending.first())

            val once = cancel("day" to "2026-12-17")
            assertEquals(
                "ביטלתי רק את הפעם של מחר ב-16:20: להשקות עציצים. התזכורת עוד חוזרת כל יום.",
                once.data["told"],
            )
            assertEquals("להשקות עציצים" to "2026-12-18T16:20", left().last())
            once.undo!!.invoke()

            // By its hour and that it repeats, and none that does not repeat in its place.
            val every = cancel("every" to "every", "at" to "16:20")
            assertEquals("ביטלתי את התזכורת שחוזרת כל יום ב-16:20: להשקות עציצים.", every.data["told"])
            assertFalse(cancel("every" to "every").ok)
            assertFalse(cancel("text" to "להוציא את הכלב").ok)
            assertEquals(listOf("לקנות חלב" to "2026-12-16T20:00"), left())
            assertEquals("ביטלתי את התזכורת: לקנות חלב, היום ב-20:00.", cancel("text" to "הקרובה").data["told"])
        }

    @Test
    fun `a reminder is found by its day and hour, said with no morning or evening`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val create = RemindersCreate(reminders, FakeAlarms()) { zone }
        for ((text, at) in listOf(
            "לקנות חלב" to "2026-12-16T20:00:00",
            "להתקשר לרונית" to "2026-12-17T14:00:00",
            "להוציא כביסה" to "2026-12-17T20:00:00",
        )) {
            create.invoke(mapOf("text" to text, "when" to at), BuiltinContext(now))
        }
        val complete = RemindersComplete(reminders, FakeAlarms()) { zone }
        suspend fun cancel(vararg args: Pair<String, Any?>) =
            complete.invoke(args.toMap(), BuiltinContext(now, dryRun = true)).data["text"]
        assertEquals("להתקשר לרונית", cancel("day" to "2026-12-17", "at" to "14:00"))
        assertEquals("להתקשר לרונית", cancel("day" to "2026-12-17"))
        // "של שמונה": 08:00, and there is only one at 20:00.
        assertEquals("לקנות חלב", cancel("at" to "08:00"))
        assertEquals("להוציא כביסה", cancel("day" to "2026-12-17", "at" to "08:00"))
        // "בשמונה בערב" is no hour of the morning.
        create.invoke(mapOf("text" to "לקחת כדור", "when" to "2026-12-19T08:00:00"), BuiltinContext(now))
        assertEquals(null, cancel("day" to "2026-12-19", "at" to "20:00"))
        assertEquals(null, cancel("day" to "2026-12-18"))
        assertEquals(null, cancel("day" to "2026-12-16", "at" to "14:00"))
    }

    @Test
    fun `reminders list keeps to the day that was asked`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val create = RemindersCreate(reminders, FakeAlarms()) { zone }
        create.invoke(mapOf("text" to "לקנות חלב", "when" to "2026-12-16T18:00:00"), BuiltinContext(now))
        create.invoke(mapOf("text" to "להתקשר לבנק", "when" to "2026-12-17T09:00:00"), BuiltinContext(now))
        create.invoke(mapOf("text" to "לשלם ארנונה", "when" to "2026-12-21T10:00:00"), BuiltinContext(now))
        val list = RemindersList(DayPlans(NoEvents, reminders) { zone }) { DayNames(HebrewDates(), CalendarDates.BOTH) }
        suspend fun count(range: String?) =
            list.invoke(listOfNotNull(range?.let { "range" to it }).toMap(), BuiltinContext(now)).data["count"]

        assertEquals(1, count("today"))
        assertEquals(1, count("tomorrow"))
        assertEquals(3, count("week"))
        assertEquals(3, count(null))
        val today = list.invoke(mapOf("range" to "today"), BuiltinContext(now)).data
        assertEquals("יש תזכורת אחת: היום 18:00 לקנות חלב", today["summary"])
        val days = list.invoke(emptyMap(), BuiltinContext(now)).data["days"] as List<*>
        assertEquals(listOf("היום", "מחר", "יום שני"), days.map { (it as Map<*, *>)["label"] })
    }

    @Test
    fun `contacts find can require a match`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        val find = ContactsFind(ContactsDirectory(app))

        // No contacts: a plain search answers "not found", and "מה המספר של…" (require) fails to say so.
        val loose = find.invoke(mapOf("query" to "דני"), BuiltinContext(now))
        assertTrue(loose.error, loose.ok)
        assertEquals(false, loose.data["found"])
        assertFalse(find.invoke(mapOf("query" to "דני", "require" to true), BuiltinContext(now)).ok)
    }

    @Test
    fun `reminders create repeats on the days that were said`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val alarms = FakeAlarms()
        val create = RemindersCreate(reminders, alarms) { zone }

        suspend fun created(days: Any?, `when`: String = "08:00"): List<Pair<String, ReminderRepeat>> {
            val result = create.invoke(mapOf("text" to "לשים את הפח", "when" to `when`, "days" to days), context)
            assertTrue(result.error, result.ok)
            val saved = reminders.pending.first().sortedBy { it.triggerAt }
            assertEquals("the soonest is the result", saved.first().id, result.data["id"])
            result.undo!!.invoke()
            assertTrue("undo removes them all", reminders.pending.first().isEmpty())
            return saved.map { local(it.triggerAt) to it.repeat }
        }

        // Wednesday 12:00: 08:00 has passed, so the first time is Thursday 08:00 or the next day asked for.
        val weekly = ReminderRepeat.WEEKLY
        assertEquals(listOf("2026-12-20T08:00" to weekly, "2026-12-22T08:00" to weekly), created(listOf(1L, 3L)))
        assertEquals(listOf("2026-12-17T08:00" to ReminderRepeat.DAILY), created((1L..7L).toList()))
        assertEquals(
            "Sunday to Thursday from a Friday starts on Sunday",
            listOf("2026-12-20T08:00" to ReminderRepeat.WEEKDAYS),
            created("1,2,3,4,5", `when` = "2026-12-18T08:00"),
        )
        assertEquals(listOf("2026-12-19T08:00" to weekly), created(listOf(7)))
        assertEquals(5, alarms.cancelled.size)
        val bad = create.invoke(mapOf("text" to "x", "when" to "08:00", "days" to listOf(8)), context)
        assertFalse(bad.ok)
    }

    @Test
    fun `reminders create starts a monthly reminder on the day of the month`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val create = RemindersCreate(reminders, FakeAlarms()) { zone }

        suspend fun first(day: Any, `when`: String = "08:00"): String {
            val args = mapOf("text" to "לשלם ועד בית", "when" to `when`, "day" to day, "repeat" to "monthly")
            val result = create.invoke(args, context)
            assertTrue(result.error, result.ok)
            val saved = reminders.pending.first().single()
            assertEquals(ReminderRepeat.MONTHLY, saved.repeat)
            assertEquals("it keeps the day it was set for", day.toString().toDouble().toInt(), saved.dayOfMonth)
            result.undo!!.invoke()
            return local(saved.triggerAt)
        }

        // Wednesday 2026-12-16 at 12:00.
        assertEquals("2026-12-20T08:00", first(20))
        assertEquals("the 10th has passed", "2027-01-10T08:00", first("10"))
        assertEquals("today at 08:00 has passed", "2027-01-16T08:00", first(16))
        assertEquals("today at 20:00 is still ahead", "2026-12-16T20:00", first(16, `when` = "20:00"))
        assertEquals("2026-12-31T09:30", first(31.0, `when` = "09:30"))
        for (bad in listOf(0, 32, "עשירי")) {
            assertFalse("$bad", create.invoke(mapOf("text" to "x", "when" to "08:00", "day" to bad), context).ok)
        }
        assertTrue(reminders.pending.first().isEmpty())
    }

    @Test
    fun `reminders create sets one for the last day of every month, and for a day of the Hebrew month`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock, HebrewYearlyDates)
        val create = RemindersCreate(reminders, FakeAlarms()) { zone }

        suspend fun times(repeat: String, day: Int? = null, `when`: String = "20:00"): Pair<Any?, List<String>> {
            val args = mapOf("text" to "לשלם שכירות", "when" to `when`, "day" to day, "repeat" to repeat)
            val result = create.invoke(args, context)
            assertTrue(result.error, result.ok)
            val saved = reminders.pending.first().single()
            val second = reminders.nextOccurrence(saved, Instant.ofEpochMilli(saved.triggerAt))
            val third = reminders.nextOccurrence(saved, second)
            result.undo!!.invoke()
            return result.data["every"] to
                listOf(saved.triggerAt, second.toEpochMilli(), third.toEpochMilli()).map(::local)
        }

        assertEquals(
            "ביום האחרון של כל חודש" to listOf("2026-12-31T20:00", "2027-01-31T20:00", "2027-02-28T20:00"),
            times("month_end"),
        )
        assertEquals(
            "ביום האחרון של כל חודש עברי" to listOf("2027-01-08T20:00", "2027-02-07T20:00", "2027-03-09T20:00"),
            times("hebrew_month_end"),
        )
        assertEquals(
            "בכל ראש חודש" to listOf("2027-01-09T07:00", "2027-02-08T07:00", "2027-03-10T07:00"),
            times("hebrew_monthly", `when` = "07:00"),
        )
        // Wednesday 2026-12-16 at 12:00 is the 6th of Tevet.
        assertEquals("2027-01-14T08:00", times("hebrew_monthly", 6, "08:00").second.first())
        assertEquals("2026-12-16T20:00", times("hebrew_monthly", 6).second.first())
    }

    @Test
    fun `reminders create sets a yearly Hebrew reminder on the date said`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock, HebrewYearlyDates)
        val create = RemindersCreate(reminders, FakeAlarms()) { zone }
        // "כל שנה בכ״ו בטבת בשמונה": the date slot gives 26 Tevet 5787, 2027-01-05.
        val args = mapOf(
            "text" to "להתקשר לדודה רותי",
            "when" to "08:00",
            "date" to "2027-01-05",
            "repeat" to "hebrew_yearly",
        )
        val result = create.invoke(args, context)
        assertTrue(result.error, result.ok)
        val saved = reminders.pending.first().single()
        assertEquals(ReminderRepeat.HEBREW_YEARLY, saved.repeat)
        assertEquals("2027-01-05T08:00", local(saved.triggerAt))
        assertEquals(26 to 10, saved.hebrewDay to saved.hebrewMonth)
        assertEquals("hebrew_yearly", result.data["repeat"])
        // The next year on 26 Tevet 5788, 2028-01-25.
        val next = reminders.nextOccurrence(saved, Instant.ofEpochMilli(saved.triggerAt))
        assertEquals("2028-01-25T08:00", local(next.toEpochMilli()))
        result.undo!!.invoke()
        assertFalse(create.invoke(args + ("date" to "כ״ו בטבת"), context).ok)
        assertFalse("a date that has passed", create.invoke(args + ("date" to "2026-12-01"), context).ok)
        assertTrue(reminders.pending.first().isEmpty())
    }

    @Test
    fun `reminders snooze keeps a repeating reminder on its time, and undo takes the copy away`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val alarms = FakeAlarms()
        val snooze = RemindersSnooze(reminders, alarms) { zone }
        val daily = reminders.create("לקחת כדור", Instant.parse("2026-12-17T06:00:00Z"), ReminderRepeat.DAILY)

        val result = snooze.invoke(mapOf("text" to "כדור", "minutes" to 10), context)
        assertTrue(result.error, result.ok)
        assertEquals("12:10", result.data["time"])
        val (copy, series) = reminders.pending.first()
        assertEquals("2026-12-16T12:10", local(copy.triggerAt))
        assertEquals("2026-12-17T08:00", local(series.triggerAt))
        assertEquals(ReminderRepeat.NONE, copy.repeat)
        assertEquals(daily, series)
        assertEquals(listOf(copy.id), alarms.scheduled.map { it.id })
        assertEquals("its alert closes", listOf(daily.id), alarms.closed)

        result.undo!!.invoke()
        assertEquals(listOf(daily), reminders.pending.first())
        assertEquals(listOf(copy.id), alarms.cancelled)
    }

    @Test
    fun `a reminder is found by its words with other letters before them`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val laundry = reminders.create("להוציא כביסה", Instant.parse("2026-12-16T16:00:00Z"))
        reminders.create("להתקשר לרופא", Instant.parse("2026-12-16T15:00:00Z"))
        suspend fun found(text: String) = reminders.findPending(mapOf("text" to text), zone)?.text
        listOf("כביסה", "לכביסה", "הכביסה", "להוציא את הכביסה", "הוצאת הכביסה").forEach { said ->
            assertEquals(said, if (said == "הוצאת הכביסה") null else laundry.text, found(said))
        }
        assertEquals("להתקשר לרופא", found("הרופא"))
        assertEquals(null, found("הבנק"))
    }

    @Test
    fun `a reminder moves to another day or hour, or later, and undo brings it back`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val alarms = FakeAlarms()
        val move = RemindersMove(reminders, alarms) { zone }
        val doctor = reminders.create("להתקשר לרופא", Instant.parse("2026-12-16T14:00:00Z"))

        suspend fun moved(vararg args: Pair<String, Any?>): String {
            val result = move.invoke(mapOf(*args), context)
            assertTrue(result.error, result.ok)
            val at = local(reminders.pending.first().first().triggerAt)
            result.undo!!.invoke()
            assertEquals(listOf(doctor), reminders.pending.first())
            return at
        }
        assertEquals("its hour stays", "2026-12-18T16:00", moved("text" to "רופא", "date" to "2026-12-18"))
        assertEquals("its day stays", "2026-12-16T18:00", moved("time" to "18:00", "by" to ""))
        assertEquals("an hour that is over", "2026-12-17T09:00", moved("time" to "09:00"))
        assertEquals("2026-12-18T10:30", moved("date" to "2026-12-18", "time" to "10:30"))
        assertEquals("later than it was", "2026-12-16T16:30", moved("by" to 1800L))
        assertEquals("from now", "2026-12-16T12:10", moved("in" to 600L))

        assertFalse("no time said", move.invoke(mapOf("text" to "רופא"), context).ok)
        assertFalse(move.invoke(mapOf("date" to "2026-12-01"), context).ok)
        assertFalse("nothing rang", move.invoke(mapOf("which" to "rang", "in" to 600L), context).ok)
        assertTrue("none of these rang", alarms.closed.isEmpty())
        val laundry = reminders.create("כביסה", Instant.parse("2026-12-16T09:00:00Z"))
        assertEquals("כביסה", move.invoke(mapOf("which" to "rang", "in" to 600L), context).data["text"])
        assertEquals("its alert closes", listOf(laundry.id), alarms.closed)
    }

    @Test
    fun `of a repeating reminder only the next time moves`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        reminders.create("לקחת כדור", Instant.parse("2026-12-17T06:00:00Z"), ReminderRepeat.DAILY)
        val result = RemindersMove(reminders, FakeAlarms()) { zone }.invoke(mapOf("time" to "10:00"), context)
        assertEquals(true, result.data["once"])
        val (copy, series) = reminders.pending.first()
        assertEquals("2026-12-17T10:00", local(copy.triggerAt))
        assertEquals("2026-12-18T08:00", local(series.triggerAt))

        result.undo!!.invoke()
        RemindersMove(reminders, FakeAlarms()) { zone }.invoke(mapOf("time" to "07:00"), context)
        assertEquals(
            "moved to an earlier hour, it does not come at its own hour too",
            listOf("2026-12-17T07:00", "2026-12-18T08:00"),
            reminders.pending.first().map { local(it.triggerAt) },
        )
    }

    @Test
    fun `again is about the repeating reminder that rang now, and not about an older one`() = runTest {
        val reminders = RemindersRepository(db.reminders(), clock)
        val milk = reminders.create("לקנות חלב", Instant.parse("2026-12-10T09:00:00Z"))
        // It rang now, and went on to its next time.
        val pill = reminders.create("לקחת כדור", Instant.parse("2026-12-17T10:00:00Z"), ReminderRepeat.DAILY)
        val alarms = FakeAlarms().apply { shown = pill.id to Instant.parse("2026-12-16T10:00:00Z") }
        val move = RemindersMove(reminders, alarms) { zone }
        val again = mapOf("which" to "rang", "in" to 600L)
        val result = move.invoke(again, context)
        assertEquals("לקחת כדור", result.data["text"])
        assertEquals("12:10", result.data["time"])
        assertEquals("its own time stays", pill, reminders.get(pill.id))
        assertEquals(milk, reminders.get(milk.id))
        assertEquals(listOf(pill.id), alarms.closed)
        result.undo!!.invoke()

        // One that rang after it, whose alert was swiped away.
        alarms.shown = pill.id to Instant.parse("2026-12-09T10:00:00Z")
        assertEquals("לקנות חלב", move.invoke(again, context).data["text"])
    }

    @Test
    fun `a day past the end of a short month is its last day`() {
        val february = LocalDateTime.of(2027, 2, 3, 10, 0)
        assertEquals("2027-02-28T08:00", onDayOfMonth(31, LocalTime.of(8, 0), february).toString())
        assertEquals("2027-03-01T08:00", onDayOfMonth(1, LocalTime.of(8, 0), february).toString())
        val leap = LocalDateTime.of(2028, 2, 1, 9, 0)
        assertEquals("2028-02-29T08:00", onDayOfMonth(30, LocalTime.of(8, 0), leap).toString())
    }

    private val context get() = BuiltinContext(now)

    private fun local(millis: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone).toString()
}

private object NoEvents : CalendarSource {
    override fun canRead() = false

    override suspend fun events(day: LocalDate): List<CalendarEntry> = emptyList()
}
