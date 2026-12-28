package io.github.efrul.ozersheli.data

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.backup.Backup
import io.github.efrul.ozersheli.data.backup.Backups
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.FormerLists
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** A backup from one installation, put back in another (docs/platform/backup.md). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class BackupsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val clock = Clock.fixed(Instant.parse("2026-12-27T20:00:00Z"), ZoneId.of("Asia/Jerusalem"))

    private inner class Installation(name: String) {
        val db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
        val store = PreferenceDataStoreFactory.create { File(folder.root, "$name.preferences_pb") }
        val notes = NotesRepository(db.notes(), clock)
        val reminders = RemindersRepository(db.reminders(), clock)
        val lists = ListsRepository(db, clock)
        val tags = Tags()
        val backups = Backups(db, store, clock, app = "0.6.0", nfcTags = tags)
    }

    private class Tags(var saved: Map<String, String> = emptyMap()) : Backups.NfcTagNames {
        override suspend fun names() = saved

        override fun replace(names: Map<String, String>) {
            saved = names
        }
    }

    private val from = Installation("from")
    private val to = Installation("to")

    @After
    fun close() {
        from.db.close()
        to.db.close()
    }

    private fun read(text: String): Backup = (Backup.read(text) as Backup.Read.Ok).backup

    @Test
    fun `everything comes back as it was, in place of what was there`() = runBlocking {
        val reminder = from.reminders.create("לקחת תרופה", clock.instant(), ReminderRepeat.DAILY)
        val note = from.notes.create("מתכון", "", rows = listOf(NoteItem(noteId = 0, text = "קמח", position = 0)))
        from.notes.setLabels(note.id, listOf("מטבח", "אפייה"))
        from.notes.setReminder(note.id, reminder.id)
        to.notes.create("פתק אחר", "שהיה שם קודם")

        val backup = read(from.backups.make().text())
        assertEquals(listOf(0, 1, 1), listOf(backup.notes, backup.lists, backup.reminders))
        assertEquals(clock.instant(), backup.madeAt)
        to.backups.restore(backup)

        assertEquals(from.notes.get(listOf(note.id)), to.notes.search(""))
        assertEquals(from.notes.items(note.id), to.notes.items(note.id))
        assertEquals(setOf("מטבח", "אפייה"), to.notes.labels(note.id).toSet())
        assertEquals(reminder, to.reminders.get(reminder.id))
        val next = to.notes.create("פתק חדש", "")
        assertTrue("a new note gets an id of its own", next.id > note.id)
    }

    /** The screens and the widgets follow the tables, and are not told of a restore. */
    @Test
    fun `whoever watches a table sees what came`() = runBlocking {
        from.lists.createList("קניות")
        val backup = from.backups.make()
        withTimeout(10_000) {
            val seen = Channel<List<String>>(Channel.UNLIMITED)
            val watching = launch { to.lists.summaries.collect { seen.send(it.map { list -> list.name }) } }
            assertEquals(emptyList<String>(), seen.receive())
            to.backups.restore(backup)
            assertEquals(listOf("קניות"), seen.receive())
            watching.cancel()
        }
    }

    @Test
    fun `the settings come too, but not those of the phone itself`() = runBlocking {
        val address = stringPreferencesKey("appearance.address")
        val order = stringSetPreferencesKey("assistant.voice_devices")
        val alert = intPreferencesKey("calendar.alert")
        val root = booleanPreferencesKey("device.root_actions")
        val source = stringPreferencesKey("updates.source")
        from.store.edit {
            it[address] = "FEMININE"
            it[order] = setOf("a", "b")
            it[root] = true
            it[source] = "https://example.com"
        }
        to.store.edit {
            it[alert] = 15
            it[source] = "https://example.org"
        }
        val text = from.backups.make().text()
        assertTrue("root_actions" !in text && "example.com" !in text)
        val start = "\"settings\": {"
        to.backups.restore(read(text.replace(start, "$start \"device.root_actions\": {\"boolean\": true},")))

        val now = to.store.data.first()
        assertEquals("FEMININE", now[address])
        assertEquals(setOf("a", "b"), now[order])
        assertNull("it is not in the backup, so it is as at first", now[alert])
        assertNull(now[root])
        assertEquals("https://example.org", now[source])
    }

    @Test
    fun `a row that does not fit changes nothing`() = runBlocking {
        to.notes.create("פתק", "שנשאר")
        from.notes.create("אחר", "")
        val broken = from.backups.make().text().replace("\"title\": \"אחר\"", "\"title\": null")
        assertThrows(Exception::class.java) { runBlocking { to.backups.restore(read(broken)) } }
        assertEquals(listOf("פתק"), to.notes.search("").map { it.title })
    }

    @Test
    fun `settings that can't be written change nothing in the tables either`() = runBlocking {
        to.notes.create("פתק", "שנשאר")
        from.notes.create("אחר", "")
        val backup = from.backups.make()
        val full = object : DataStore<Preferences> {
            override val data = to.store.data

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("no space left")
        }
        to.tags.saved = mapOf("04010203" to "המטבח")
        val backups = Backups(to.db, full, clock, app = "0.6.0", nfcTags = to.tags)
        assertThrows(IOException::class.java) { runBlocking { backups.restore(backup) } }
        assertEquals(listOf("פתק"), to.notes.search("").map { it.title })
        assertEquals(mapOf("04010203" to "המטבח"), to.tags.saved)
    }

    @Test
    fun `a row that points at nothing changes nothing, and the database goes on`() = runBlocking {
        to.notes.create("פתק", "שנשאר")
        val broken = """{"format": "ozer-backup/1", "database": 11, "tables": {"notes": [], "note_items": [
            {"id": 1, "noteId": 77, "text": "קמח", "done": 0, "position": 0}]}}"""
        assertThrows(Exception::class.java) { runBlocking { to.backups.restore(read(broken)) } }
        to.notes.create("אחרי", "")
        assertEquals(setOf("פתק", "אחרי"), to.notes.search("").map { it.title }.toSet())
    }

    @Test
    fun `what an automation has to put back on this phone is still there after a restore`() = runBlocking {
        val automations = AutomationsRepository(to.db, clock)
        val saved = automations.add("{}", "כל לילה")
        val gone = automations.add("{}", "בדרך לעבודה")
        val backup = to.backups.make().text().replace("\"id\": \"${gone.id}\"", "\"id\": \"other\"")
        for (id in listOf(saved.id, gone.id)) {
            automations.keepRestores(id, "{\"on\": true}", listOf(Triple("s1", "ringer.set", "{}")))
        }
        to.backups.restore(read(backup))
        assertEquals(listOf("ringer.set"), automations.restores(saved.id).map { it.toolId })
        assertEquals("and not of one that did not come back", 1, automations.restoreEnds().size)
    }

    @Test
    fun `the NFC tags come back in place of those that were there`() = runBlocking {
        from.tags.saved = mapOf("04010203" to "המטבח", "0499aabb" to "מיטה")
        to.tags.saved = mapOf("04777777" to "אוטו")
        val backup = read(from.backups.make().text())
        to.backups.restore(backup)
        assertEquals(from.tags.saved, to.tags.saved)
        from.tags.saved = emptyMap()
        to.backups.restore(read(from.backups.make().text()))
        assertEquals("a phone that had none", emptyMap<String, String>(), to.tags.saved)
    }

    /** A name is of the tag and not of a row, so the ones of here stay right with the automations of an older file. */
    @Test
    fun `an older backup without the NFC tags leaves those that are here`() = runBlocking {
        to.tags.saved = mapOf("04010203" to "המטבח")
        to.backups.restore(read("""{"format": "ozer-backup/1", "database": 11, "tables": {"notes": []}}"""))
        assertEquals(mapOf("04010203" to "המטבח"), to.tags.saved)
        val edited = """{"format": "ozer-backup/1", "database": 11, "nfc_tags": {"04010203": [1], "04aa": "מיטה"}}"""
        to.backups.restore(read(edited))
        assertEquals("what is not a name is left out", mapOf("04aa" to "מיטה"), to.tags.saved)
    }

    /** As an app of before the tags reads a file of today: the rest comes, and a newer field is no newer format. */
    @Test
    fun `a field that is not known is passed over`() = runBlocking {
        from.notes.create("בגיבוי", "")
        val text = from.backups.make().text().replaceFirst("{", "{ \"later\": {\"a\": 1},")
        to.backups.restore(read(text))
        assertEquals(listOf("בגיבוי"), to.notes.search("").map { it.title })
    }

    @Test
    fun `an older backup without a column or a table fits`() = runBlocking {
        val old = """{"format": "ozer-backup/1", "database": 6, "tables": {"notes": [
            {"id": 5, "title": "ישן", "createdAt": 1, "updatedAt": 2, "gone": "x"}]}}"""
        val reminder = to.reminders.create("לקחת תרופה", clock.instant())
        to.backups.restore(read(old))
        assertEquals(listOf(5L), to.notes.search("").map { it.id })
        assertEquals("what the file does not know stays", reminder, to.reminders.get(reminder.id))
    }

    @Test
    fun `the lists of an older backup are notes now, with all of their items`() = runBlocking {
        val old = """{"format": "ozer-backup/1", "database": 11, "tables": {
            "notes": [{"id": 2, "title": "לחופשה", "body": "", "pinned": 0, "createdAt": 1, "updatedAt": 2, "checklist": 1},
                {"id": 3, "title": "מתכון", "body": "קמח", "pinned": 0, "createdAt": 1, "updatedAt": 2, "checklist": 0}],
            "note_items": [{"id": 5, "noteId": 2, "text": "כובע", "done": 0, "position": 0}],
            "lists": [{"id": 2, "name": "קניות", "icon": "cart", "pinned": 1, "position": 0, "createdAt": 7},
                {"id": 6, "name": "ריקה", "icon": null, "pinned": 0, "position": 1, "createdAt": 8}],
            "list_items": [
                {"id": 5, "listId": 2, "text": "חלב", "done": 0, "position": 1, "createdAt": 30, "quantity": "×2"},
                {"id": 9, "listId": 2, "text": "לחם", "done": 1, "position": 0, "createdAt": 40, "quantity": null}]}}"""
        val backup = read(old)
        assertEquals(listOf(1, 3), listOf(backup.notes, backup.lists))
        to.lists.createList("שהייתה כאן קודם")
        to.backups.restore(backup)
        val shopping = to.lists.findList("קניות")!!
        assertEquals(FormerLists.noteId(2), shopping.id)
        assertEquals(listOf(true, 7L, 40L), shopping.run { listOf(pinned, createdAt, updatedAt) })
        val items = to.lists.get(shopping.id)!!.items.sortedBy { it.position }
        assertEquals(listOf("לחם", "חלב"), items.map { it.text })
        assertEquals(listOf(true to null, false to "×2"), items.map { it.done to it.quantity })
        assertEquals(listOf("כובע"), to.notes.items(2).map { it.text })
        assertEquals(setOf("קניות", "ריקה", "לחופשה"), to.lists.allLists().map { it.name }.toSet())
        assertEquals("קמח", to.notes.get(3)!!.body)
    }

    @Test
    fun `lists come back with their quantities, checks and order`() = runBlocking {
        val list = from.lists.createList("קניות")
        val (milk) = from.lists.addItems(list.id, listOf("2 חלב", "לחם"))
        from.lists.setDone(milk.id, true)
        to.backups.restore(read(from.backups.make().text()))
        assertEquals(from.lists.get(list.id), to.lists.get(list.id))
    }

    @Test
    fun `a file too long to be a backup is not read whole`() {
        val endless = object : InputStream() {
            override fun read() = 0

            override fun read(b: ByteArray, off: Int, len: Int) = len
        }
        assertNull(Backup.textOf(endless, most = 100_000))
        assertEquals("שלום", Backup.textOf("שלום".byteInputStream()))
    }

    @Test
    fun `another file, and a backup of a later version, are not read`() {
        assertEquals(Backup.Read.NotABackup, Backup.read("שלום"))
        assertEquals(Backup.Read.NotABackup, Backup.read("[1]"))
        assertEquals(Backup.Read.NotABackup, Backup.read("""{"format": "ozer-log/1"}"""))
        assertEquals(Backup.Read.Newer, Backup.read("""{"format": "ozer-backup/2"}"""))
        assertEquals(Backup.Read.Newer, Backup.read("""{"format": "ozer-backup/1", "database": 999}"""))
    }
}
