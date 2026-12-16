package io.github.efrul.ozersheli.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.data.repo.HistoryRepository
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RepositoriesTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    // Wednesday 2026-12-16 12:00 in Israel.
    private val clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), zone)
    private lateinit var db: OzerDatabase

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun notes_createAppendSearchAndRestore() = runTest {
        val repo = NotesRepository(db.notes(), clock)
        val note = repo.create("מתכון", "קמח, ביצים")
        repo.create("ביטוח רכב", "לבדוק עד סוף החודש", pinned = true)

        val appended = repo.append(note.id, "סוכר")
        assertEquals("קמח, ביצים\nסוכר", appended?.body)

        val notes = repo.notes.first()
        assertEquals("pinned note comes first", "ביטוח רכב", notes.first().title)
        assertEquals(listOf("ביטוח רכב"), repo.search("ביטוח").map { it.title })
        assertEquals("מתכון", repo.findByTitle("הפתק של המתכון".removePrefix("הפתק של "))?.title)

        repo.delete(note.id)
        assertNull(repo.get(note.id))
        repo.restore(appended!!)
        assertEquals("סוכר", repo.get(note.id)?.body?.lines()?.last())
    }

    @Test
    fun lists_findOrCreateAddToggleAndClear() = runTest {
        val repo = ListsRepository(db, clock)
        val (list, created) = repo.findOrCreate("רשימת הקניות")
        assertTrue(created)
        assertEquals("קניות", list.name)
        assertEquals(list.id, repo.findList("הקניות")?.id)
        assertEquals(list.id, repo.findOrCreate("קניות").first.id)

        val added = repo.addItems(list.id, listOf("חלב", " ", "לחם", "ביצים"))
        assertEquals(listOf("חלב", "לחם", "ביצים"), added.map { it.text })
        repo.toggle(added[0].id)
        repo.setDone(added[1].id, true)

        val summary = repo.summaries.first().single()
        assertEquals(3, summary.total)
        assertEquals(2, summary.doneCount)

        val sorted = repo.get(list.id)!!.sortedItems
        assertEquals("open items first", "ביצים", sorted.first().text)

        assertEquals(listOf("לחם"), repo.findItems(list.id, "לחם").map { it.text })
        val cleared = repo.clearDone(list.id)
        assertEquals(2, cleared.size)
        assertEquals(listOf("ביצים"), repo.get(list.id)!!.items.map { it.text })

        repo.restoreItems(cleared)
        assertEquals(3, repo.get(list.id)!!.items.size)

        repo.deleteList(list.id)
        assertTrue("items are deleted with their list", repo.summaries.first().isEmpty())
    }

    @Test
    fun reminders_completeRepeatAndSnooze() = runTest {
        val repo = RemindersRepository(db.reminders(), clock)
        val tomorrow8 = ZonedDateTime.of(2026, 12, 17, 8, 0, 0, 0, zone).toInstant()
        val once = repo.create("לקנות חלב", tomorrow8)
        val daily = repo.create("תרופה", tomorrow8, ReminderRepeat.DAILY)

        assertEquals(listOf(once.id, daily.id), repo.pending.first().map { it.id })

        val done = repo.complete(once.id)!!
        assertTrue(done.done)
        assertEquals(clock.millis(), done.doneAt)

        val moved = repo.complete(daily.id)!!
        assertFalse("a repeating reminder stays pending", moved.done)
        assertEquals(ZonedDateTime.of(2026, 12, 18, 8, 0, 0, 0, zone).toInstant().toEpochMilli(), moved.triggerAt)

        val snoozed = repo.snooze(once.id, 10)!!
        assertFalse(snoozed.done)
        assertEquals(clock.millis() + 600_000, snoozed.triggerAt)
    }

    @Test
    fun reminders_weekdaysSkipFridayAndSaturday() = runTest {
        val repo = RemindersRepository(db.reminders(), clock)
        val thursday = ZonedDateTime.of(2026, 12, 17, 7, 0, 0, 0, zone).toInstant()
        val reminder = repo.create("אימון", thursday, ReminderRepeat.WEEKDAYS)
        val afterThursday = ZonedDateTime.of(2026, 12, 17, 9, 0, 0, 0, zone).toInstant()
        val next = ZonedDateTime.ofInstant(repo.nextOccurrence(reminder, afterThursday), zone)
        assertEquals(DayOfWeek.SUNDAY, next.dayOfWeek)
        assertEquals(20, next.dayOfMonth)
    }

    @Test
    fun history_recordsAndReadsBack() = runTest {
        val repo = HistoryRepository(db.history(), clock)
        repo.record("פנס", "VOICE", "DONE", toolId = "torch.set", say = "הדלקתי את הפנס")
        val last = repo.last()
        assertNotNull(last)
        assertEquals("torch.set", last!!.toolId)
        assertEquals(1, repo.recent().first().size)
    }

    @Test
    fun hebrewText_listKeys() {
        assertEquals("קניות", HebrewText.listKey("רשימת הקניות"))
        assertEquals("קניות", HebrewText.listKey("רשימת קניות"))
        assertEquals("קניות", HebrewText.listKey("הקניות"))
        assertEquals("קניות", HebrewText.listDisplayName("רשימת הקניות"))
        assertEquals("שלום עולם", HebrewText.normalize("  שָׁלוֹם,   עולם! "))
    }
}
