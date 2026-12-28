package io.github.efrul.ozersheli.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Arming
import io.github.efrul.ozersheli.data.model.AutomationOptions
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.AutomationWords
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.EventRepeat
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.options
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.data.repo.EventsRepository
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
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
    fun notes_searchFindsEveryWordOfTheQueryInAnyOrder() = runTest {
        val repo = NotesRepository(db.notes(), clock)
        repo.create("", "קוד אזעקה: 4521")
        repo.create("", "הסיסמה לראוטר בסלון היא 77abc")
        assertEquals(listOf("קוד אזעקה: 4521"), repo.search("הקוד של האזעקה").map { it.body })
        assertEquals(listOf("קוד אזעקה: 4521"), repo.search("האזעקה").map { it.body })
        assertEquals(1, repo.search("הסיסמה של הראוטר").size)
        assertTrue(repo.search("הקוד של השער").isEmpty())
    }

    @Test
    fun lists_reorderPutsItemsInTheDraggedOrder() = runTest {
        // The list screen's drag (the design review, D9): the saved order is the order shown.
        val repo = ListsRepository(db, clock)
        val list = repo.createList("קניות")
        val (milk, bread, eggs) = repo.addItems(list.id, listOf("חלב", "לחם", "ביצים"))
        repo.reorder(list.id, listOf(eggs.id, milk.id, bread.id, 999L))
        assertEquals(listOf("ביצים", "חלב", "לחם"), repo.get(list.id)!!.sortedItems.map { it.text })
        // A removed item, as the screen showed it, comes back in its place ("ביטול" in the snackbar).
        val shown = repo.get(list.id)!!.items.first { it.id == milk.id }
        repo.removeItems(listOf(shown))
        assertEquals(listOf("ביצים", "לחם"), repo.get(list.id)!!.sortedItems.map { it.text })
        repo.restoreItems(listOf(shown))
        assertEquals(listOf("ביצים", "חלב", "לחם"), repo.get(list.id)!!.sortedItems.map { it.text })
    }

    @Test
    fun lists_keepAQuantityApartFromTheItem() = runTest {
        // The design review, D39: "2 חלב" is "חלב" with "×2" at the side of the row, and removing "2 חלב" finds it.
        val repo = ListsRepository(db, clock)
        val list = repo.createList("קניות")
        val added = repo.addItems(list.id, listOf("2 חלב", "קילו עגבניות", "10 פיתות", "חלב 3%"))
        assertEquals(listOf("חלב", "עגבניות", "פיתות", "חלב 3%"), added.map { it.text })
        assertEquals(listOf("×2", "1 ק״ג", "10", null), added.map { it.quantity })
        val stored = repo.get(list.id)!!.sortedItems
        assertEquals(added.map { it.text to it.quantity }, stored.map { it.text to it.quantity })
        assertEquals(listOf(added[0].id), repo.findItems(list.id, "2 חלב").map { it.id })
        assertEquals(listOf(added[1].id), repo.findItems(list.id, "עגבניות").map { it.id })
    }

    @Test
    fun lists_severalAreCheckedAndUncheckedAtOnce() = runTest {
        val repo = ListsRepository(db, clock)
        val list = repo.createList("קניות")
        val (milk, bread, _) = repo.addItems(list.id, listOf("חלב", "לחם", "ביצים"))
        repo.setDone(listOf(milk, bread), true)
        assertEquals(listOf("חלב", "לחם"), repo.get(list.id)!!.items.filter { it.done }.map { it.text })
        repo.setDone(listOf(milk, bread), false)
        assertEquals(emptyList<String>(), repo.get(list.id)!!.items.filter { it.done }.map { it.text })
    }

    @Test
    fun lists_eachStepOfAQuantityCounts() = runTest {
        // Two quick taps on "+": the second is one more of what the first made, not of what the screen showed.
        val repo = ListsRepository(db, clock)
        val list = repo.createList("קניות")
        val (milk) = repo.addItems(list.id, listOf("חלב"))
        repeat(2) { repo.stepQuantity(milk.id, up = true) }
        assertEquals("×3", repo.get(list.id)!!.items.single().quantity)
        repeat(2) { repo.stepQuantity(milk.id, up = false) }
        assertEquals(null, repo.get(list.id)!!.items.single().quantity)
    }

    @Test
    fun lists_aNewQuantityTellsTheWidgets() = runTest {
        // The widget shows "×2" too, so a change of only that has to redraw it.
        val repo = ListsRepository(db, clock)
        val list = repo.createList("קניות")
        val (milk) = repo.addItems(list.id, listOf("חלב"))
        val before = repo.itemChanges.first()
        repo.updateItem(milk.copy(quantity = "×2"))
        assertNotEquals(before, repo.itemChanges.first())
    }

    @Test
    fun lists_movedItemsGoToTheEndOfTheOtherList_andBackToTheirPlace() = runTest {
        val repo = ListsRepository(db, clock)
        val shopping = repo.createList("קניות")
        val home = repo.createList("בית")
        val (milk, bulb, tape) = repo.addItems(shopping.id, listOf("חלב", "נורה", "3 דבק"))
        repo.addItems(home.id, listOf("וילון"))
        repo.moveItems(listOf(bulb, tape), home.id)
        assertEquals(listOf("חלב"), repo.get(shopping.id)!!.sortedItems.map { it.text })
        assertEquals(listOf("וילון", "נורה", "דבק"), repo.get(home.id)!!.sortedItems.map { it.text })
        assertEquals("×3", repo.get(home.id)!!.sortedItems.last().quantity)
        repo.putBack(listOf(bulb, tape))
        assertEquals(listOf(milk, bulb, tape).map { it.id }, repo.get(shopping.id)!!.sortedItems.map { it.id })
        assertEquals(listOf("וילון"), repo.get(home.id)!!.sortedItems.map { it.text })
    }

    @Test
    fun lists_aDragLeavesTheCheckedItemsInTheirPlaces() = runTest {
        val repo = ListsRepository(db, clock)
        val list = repo.createList("קניות")
        val (milk, bread, eggs) = repo.addItems(list.id, listOf("חלב", "לחם", "ביצים"))
        repo.setDone(bread.id, true)
        repo.reorder(list.id, listOf(eggs.id, milk.id))
        repo.setDone(bread.id, false)
        assertEquals(listOf("ביצים", "לחם", "חלב"), repo.get(list.id)!!.sortedItems.map { it.text })
    }

    /** The editor keeps the title as it is typed, and what is said of a list is "ברשימת סידורים: …". */
    @Test
    fun `a space at the end of a title is no part of the name of a list`() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val repo = ListsRepository(db, clock)
        val id = repo.createList("סידורים").id
        notes.write(id, "סידורים ", "", null, pinned = false, rows = emptyList())
        assertEquals("סידורים", repo.all.first().single().list.name)
        assertEquals("סידורים", repo.summaries.first().single().name)
    }

    @Test
    fun lists_aChecklistNoteIsAList() = runTest {
        val repo = ListsRepository(db, clock)
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create("לחופשה", "", rows = rows("כובע"))
        val text = notes.create("מתכון", "קמח")
        val unnamed = notes.create("", "", rows = rows("מגבת"))
        assertEquals(note.id, repo.findList("לחופשה")?.id)
        assertNull("a note without rows is not one", repo.findList("מתכון"))
        assertNull("one without a name is not found by any", repo.findList("כלום"))
        assertEquals(setOf("לחופשה", "מגבת"), repo.summaries.first().map { it.name }.toSet())
        repo.addItems(note.id, listOf("2 מגבות"))
        assertEquals(listOf("כובע" to null, "מגבות" to "2"), notes.items(note.id).map { it.text to it.quantity })

        // Put away or thrown out, it is not found, and what was taken out of it can still go back.
        val hat = repo.get(note.id)!!.sortedItems.first()
        repo.removeItems(listOf(hat))
        notes.archive(listOf(note.id))
        notes.throwOut(listOf(unnamed.id))
        assertTrue(repo.allLists().isEmpty())
        repo.restoreItems(listOf(hat))
        assertEquals(listOf("כובע", "מגבות"), notes.items(note.id).map { it.text })
        assertEquals(false, notes.get(text.id)!!.checklist)
    }

    @Test
    fun lists_ofTwoOfANameTheLastOneWrittenAnswers() = runTest {
        val old = ListsRepository(db, clock).createList("קניות")
        val repo = ListsRepository(db, Clock.offset(clock, Duration.ofSeconds(5)))
        val new = repo.createList("קניות")
        assertEquals(new.id, repo.findList("קניות")?.id)
        ListsRepository(db, Clock.offset(clock, Duration.ofSeconds(9))).addItems(old.id, listOf("חלב"))
        assertEquals(old.id, repo.findExactly("קניות")?.id)
    }

    /** What an editor writes, beside what was done to the same note elsewhere since it read it. */
    @Test
    fun notes_anEditKeepsWhatWasDoneElsewhere() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val lists = ListsRepository(db, clock)
        val note = notes.create("קניות", "", rows = rows("חלב", "לחם", "ביצים", "מלח"))
        val was = notes.items(note.id)
        val (milk, bread, eggs, salt) = was
        lists.toggle(bread.id)
        lists.removeItems(listOf(salt))
        lists.addItems(note.id, listOf("קפה"))
        val now = listOf(eggs, milk.copy(text = "חלב סויה"), bread, salt, NoteItem(id = -1, noteId = 0, text = "תה"))
        val ids = notes.edit(note.id, "קניות", "", null, false, now, was)!!
        val stored = notes.items(note.id).sortedBy { it.position }
        assertEquals(listOf("ביצים", "חלב סויה", "לחם", "תה", "קפה"), stored.map { it.text })
        assertTrue("checked in a widget", stored[2].done)
        assertEquals(listOf(eggs.id, milk.id, bread.id, null, stored[3].id), ids)
        assertNull(notes.edit(999, "", "", null, false, null, null))

        // A row that is in another list since is a new one here.
        val other = lists.createList("אחרת")
        lists.moveItems(listOf(stored[0]), other.id)
        val back = notes.edit(note.id, "קניות", "", null, false, stored, stored.drop(1))!!
        assertNotEquals(eggs.id, back.first())
        assertEquals(listOf("ביצים"), lists.get(other.id)!!.items.map { it.text })
        assertEquals(5, notes.items(note.id).size)
    }

    @Test
    fun notes_aCheckOrAColorDoesNotCountAsWriting() = runTest {
        val note = NotesRepository(db.notes(), clock).create("קניות", "", rows = rows("חלב", "לחם"))
        val notes = NotesRepository(db.notes(), Clock.offset(clock, Duration.ofSeconds(5)))
        val was = notes.items(note.id)
        val checked = was.map { it.copy(done = true) }
        notes.edit(note.id, "קניות", "", "green", true, checked, was)
        assertEquals(note.copy(color = "green", pinned = true), notes.get(note.id))
        notes.edit(note.id, "קניות", "", "green", true, checked.reversed(), checked)
        assertTrue(notes.get(note.id)!!.updatedAt > note.updatedAt)
    }

    @Test
    fun lists_whatIsTakenBackAfterItsListWasDeletedStaysOut() = runTest {
        val repo = ListsRepository(db, clock)
        val old = repo.createList("ישן")
        val shopping = repo.createList("קניות")
        val (milk, bread) = repo.addItems(old.id, listOf("חלב", "לחם"))
        repo.removeItems(listOf(bread))
        repo.moveItems(listOf(milk), shopping.id)
        repo.deleteList(old.id)
        repo.putBack(listOf(milk))
        repo.restoreItems(listOf(bread))
        assertEquals(listOf("חלב"), repo.get(shopping.id)!!.items.map { it.text })
    }

    @Test
    fun lists_aNameThatWasTypedIsTheNameOfTheList() = runTest {
        val repo = ListsRepository(db, clock)
        val shopping = repo.createList("קניות")
        assertEquals(shopping.id, repo.named("קניות").id)
        assertNotEquals("not the one that it starts like", shopping.id, repo.named("קניות לשבת").id)
        assertEquals("הורים", repo.named("הורים").name)
        assertEquals(3, repo.allLists().size)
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
        assertEquals("checked items are under the others", listOf("ביצים", "חלב", "לחם"), sorted.map { it.text })
        repo.setDone(added[0].id, false)
        val back = repo.get(list.id)!!.sortedItems
        assertEquals("unchecked, it is in its place again", listOf("חלב", "ביצים", "לחם"), back.map { it.text })
        repo.setDone(added[0].id, true)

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

        val snoozed = repo.snooze(once.id, 10).single()
        assertEquals("a one-time reminder moves", once.id, snoozed.id)
        assertFalse(snoozed.done)
        assertEquals(clock.millis() + 600_000, snoozed.triggerAt)
    }

    @Test
    fun reminders_snoozeKeepsARepeatingReminderOnItsTime() = runTest {
        val repo = RemindersRepository(db.reminders(), clock)
        // A daily 08:00 reminder that fired this morning and moved on to tomorrow.
        val tomorrow8 = at(2026, 12, 17, 8, 0)
        val daily = repo.create("תרופה", tomorrow8, ReminderRepeat.DAILY)

        val snoozed = repo.snooze(daily.id, 10).single()
        assertTrue("snoozing adds a one-time copy", snoozed.id != daily.id)
        assertEquals(ReminderRepeat.NONE, snoozed.repeat)
        assertEquals("תרופה", snoozed.text)
        assertEquals(clock.millis() + 600_000, snoozed.triggerAt)
        assertEquals("the daily one keeps its time", tomorrow8.toEpochMilli(), repo.get(daily.id)!!.triggerAt)

        // "Tomorrow" at the reminder's own time: the copy stands for tomorrow's time, which is skipped.
        val (copy, series) = repo.remindAgain(daily.id, tomorrow8)
        assertEquals(tomorrow8.toEpochMilli(), copy.triggerAt)
        assertEquals(ReminderRepeat.NONE, copy.repeat)
        assertEquals(daily.id, series.id)
        assertEquals(at(2026, 12, 18, 8, 0).toEpochMilli(), series.triggerAt)
        assertEquals(series, repo.get(daily.id))

        // Snoozed before it is due: this week's time is skipped, the copy is due instead.
        val weekly = repo.create("פח", at(2026, 12, 16, 12, 5), ReminderRepeat.WEEKLY)
        val changed = repo.snooze(weekly.id, 10).map { it.triggerAt }
        assertEquals(listOf(clock.millis() + 600_000, at(2026, 12, 23, 12, 5).toEpochMilli()), changed)
        assertTrue(repo.remindAgain(-1, tomorrow8).isEmpty())
    }

    @Test
    fun reminders_monthlyKeepsItsDayAfterAShortMonth() = runTest {
        val repo = RemindersRepository(db.reminders(), clock)
        val rent = repo.create("שכירות", at(2027, 1, 31, 9, 0), ReminderRepeat.MONTHLY)
        assertEquals(31, rent.dayOfMonth)
        assertEquals(at(2027, 2, 28, 9, 0).toEpochMilli(), repo.complete(rent.id)!!.triggerAt)
        assertEquals("back to the 31st", at(2027, 3, 31, 9, 0).toEpochMilli(), repo.complete(rent.id)!!.triggerAt)
        assertEquals(at(2027, 4, 30, 9, 0).toEpochMilli(), repo.complete(rent.id)!!.triggerAt)

        // First due on a short month's last day, for the 30th.
        val fee = repo.create("ועד בית", at(2028, 2, 29, 8, 0), ReminderRepeat.MONTHLY, dayOfMonth = 30)
        assertEquals(at(2028, 3, 30, 8, 0).toEpochMilli(), repo.complete(fee.id)!!.triggerAt)

        assertNull("only a monthly reminder has a day", repo.create("חלב", at(2027, 1, 31, 9, 0)).dayOfMonth)
        val old = rent.copy(id = 0, dayOfMonth = null, triggerAt = at(2027, 2, 28, 9, 0).toEpochMilli())
        val next = repo.nextOccurrence(old, at(2027, 2, 28, 9, 0))
        assertEquals("a reminder made before version 2 keeps its date's day", at(2027, 3, 28, 9, 0), next)
    }

    @Test
    fun reminders_editKeepsAMonthlyDayOnTheSameDate() = runTest {
        val repo = RemindersRepository(db.reminders(), clock)
        val rent = repo.create("שכירות", at(2027, 2, 28, 9, 0), ReminderRepeat.MONTHLY, dayOfMonth = 31)

        val renamed = repo.edit(rent.id, "שכירות לבעל הבית", at(2027, 2, 28, 10, 0), ReminderRepeat.MONTHLY)!!
        assertEquals("שכירות לבעל הבית", renamed.text)
        assertEquals(at(2027, 2, 28, 10, 0).toEpochMilli(), renamed.triggerAt)
        assertEquals("the same date keeps the day", 31, renamed.dayOfMonth)

        val moved = repo.edit(rent.id, "שכירות", at(2027, 3, 15, 9, 0), ReminderRepeat.MONTHLY)!!
        assertEquals(15, moved.dayOfMonth)
        assertNull(repo.edit(rent.id, "שכירות", at(2027, 3, 15, 9, 0), ReminderRepeat.DAILY)!!.dayOfMonth)
        assertEquals(moved.copy(repeat = ReminderRepeat.DAILY, dayOfMonth = null), repo.get(rent.id))
        assertNull(repo.edit(-1, "x", at(2027, 3, 15, 9, 0), ReminderRepeat.NONE))
    }

    /** How a reminder alerts is its own: kept when it is changed, and when it comes again later. */
    @Test
    fun reminders_keepTheirWayToAlert() = runTest {
        val repo = RemindersRepository(db.reminders(), clock)
        val at = at(2027, 3, 1, 9, 0)
        assertNull("as the settings say", repo.create("רגילה", at, ReminderRepeat.NONE).alertStyle)

        val pill = repo.create("כדור", at, ReminderRepeat.DAILY, alertStyle = AlertStyle.FULL)
        val again = repo.remindAgain(pill.id, at.plusSeconds(600)).first()
        assertNotEquals("the daily one stays, and one more comes today", pill.id, again.id)
        assertEquals(AlertStyle.FULL, again.alertStyle)

        val changed = repo.edit(pill.id, "כדור", at, ReminderRepeat.DAILY, alertStyle = AlertStyle.RING)!!
        assertEquals(AlertStyle.RING, changed.alertStyle)
        assertEquals(AlertStyle.RING, repo.get(pill.id)!!.alertStyle)
        assertNull(repo.edit(pill.id, "כדור", at, ReminderRepeat.DAILY)!!.alertStyle)
    }

    /** Which events have an alert to wait for: those that start from now on, and every one that repeats. */
    @Test
    fun events_withAlerts() = runTest {
        val repo = EventsRepository(db.events(), clock)
        fun event(title: String, at: Instant, reminders: String?, repeat: EventRepeat = EventRepeat.NONE) =
            CalendarEvent(
                title = title,
                startAt = at.toEpochMilli(),
                repeat = repeat,
                reminders = reminders,
                createdAt = 0,
                updatedAt = 0,
            )
        repo.save(event("עבר", at(2027, 1, 1, 9, 0), "30"))
        repo.save(event("בלי", at(2027, 3, 1, 9, 0), null))
        repo.save(event("יש", at(2027, 3, 1, 9, 0), "1440, 30,30"))
        repo.save(event("שבועי", at(2027, 1, 1, 9, 0), "0", EventRepeat.WEEKLY))
        val found = repo.withAlerts(at(2027, 2, 1, 0, 0))
        assertEquals(setOf("יש", "שבועי"), found.map { it.title }.toSet())
        assertEquals("the earliest first, each once", listOf(1440, 30), found.single { it.title == "יש" }.alerts)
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

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant()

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
    fun history_aDeletedRequestComesBackInItsPlace() = runTest {
        val repo = HistoryRepository(db.history(), clock)
        listOf("פנס", "מה השעה", "מתי השקיעה").forEach { repo.record(it, "TYPED", "done") }
        val before = repo.recent().first()
        val deleted = repo.delete(before[1].id)
        assertEquals(before[1], deleted)
        assertEquals(2, repo.recent().first().size)
        assertNull("gone already", repo.delete(before[1].id))
        repo.restore(deleted!!)
        assertEquals(before, repo.recent().first())
    }

    @Test
    fun automations_saveArmFireAndDelete() = runTest {
        val repo = AutomationsRepository(db, clock)
        val plan = """{"ir":"ozer-plan/1","kind":"automation","steps":[]}"""
        val saved = repo.add(plan, "כל יום ב-07:00: פנס: תדליק", id = "a1")
        assertEquals(saved, repo.get("a1"))
        assertTrue(saved.enabled)
        assertEquals(0, saved.runs)
        assertNull(saved.nextAt)

        val next = Arming(at = 1_800_000_000_000, text = "כל יום ב-07:00", data = """{"at":"x"}""")
        val armed = repo.armed("a1", next)
        assertEquals(1_800_000_000_000, armed?.nextAt)
        assertEquals("כל יום ב-07:00", repo.get("a1")?.nextText)
        assertNull("an automation that is gone is not armed", repo.armed("gone", next))

        // A run is recorded with the automation's state after it and what it is armed for next, and the history is
        // the latest first.
        val run = AutomationRunEntry(automationId = "a1", firedAt = clock.millis(), outcome = "ran", say = "הדלקתי")
        val tomorrow = next.copy(at = next.at!! + 86_400_000)
        val ran = repo.fired("a1", runs = 1, lastRunAt = clock.millis(), enabled = true, run = run, next = tomorrow)
        assertEquals(1, ran?.runs)
        assertEquals(tomorrow.at, ran?.nextAt)
        assertEquals(ran, repo.get("a1"))

        // The last run `repeat` allows turns it off, and an automation that is off keeps no alarm.
        val last = run.copy(firedAt = clock.millis() + 1)
        val done = repo.fired("a1", runs = 2, lastRunAt = last.firedAt, enabled = false, run = last, next = next)
        assertEquals(false, done?.enabled)
        assertNull(done?.nextAt)
        assertNull(done?.nextText)
        assertEquals(listOf(clock.millis() + 1, clock.millis()), repo.runs("a1").first().map { it.firedAt })
        assertNull(repo.armed("a1", next)?.nextAt)

        assertEquals(true, repo.setEnabled("a1", true)?.enabled)
        assertEquals(listOf("a1"), repo.automations.first().map { it.id })
        assertNull("a gone automation records no run", repo.fired("gone", 1, null, true, run, next))

        // Deleting an automation deletes its runs with it.
        repo.delete("a1")
        assertNull(repo.get("a1"))
        assertTrue(repo.recentRuns().first().isEmpty())
    }

    @Test
    fun automations_waitingForAnEventAreThoseOnWithoutAnAlarm() = runTest {
        val repo = AutomationsRepository(db, clock)
        repo.add("{}", "בכל פעם שמחברים אוזניות: פנס: תדליק", id = "event")
        repo.add("{}", "כל יום ב-07:00: פנס: תדליק", id = "time")
        repo.add("{}", "פעם אחת: פנס: תדליק", id = "done")
        val headphones = Arming(at = null, text = "כשמחברים אוזניות", data = """{"watch":"headphones"}""")
        val event = repo.armed("event", headphones)
        assertNull(event?.nextAt)
        assertEquals("כשמחברים אוזניות", event?.nextText)
        repo.armed("time", Arming(at = 1_800_000_000_000, text = "כל יום ב-07:00", data = "{}"))
        repo.armed("done", null)
        assertEquals(listOf("event"), repo.watchingNow().map { it.id })
        assertEquals(listOf("event"), repo.watching.first().map { it.id })

        // Turned off, it waits for nothing, and keeps nothing armed.
        repo.setEnabled("event", false)
        assertTrue(repo.watchingNow().isEmpty())
        assertNull(repo.armed("event", headphones)?.nextData)
    }

    @Test
    fun automations_howOneRunsIsChosenApartFromWhatItDoes() = runTest {
        val repo = AutomationsRepository(db, clock)
        val saved = repo.add("{}", "כשאומרים \"לילה טוב\": פנס: תכבה", id = "a1")
        assertEquals(AutomationOptions(), saved.options)

        val quiet = repo.setOptions("a1") { it.copy(notifyAfterRun = false, askFirst = true) }
        assertEquals(AutomationOptions(notifyAfterRun = false, askFirst = true), quiet?.options)
        assertEquals(quiet, repo.get("a1"))
        assertEquals("the other choices stay", true, repo.setOnEnd("a1", SavedAutomation.END_RESTORE)?.askFirst)
        assertEquals(SavedAutomation.END_RESTORE, repo.get("a1")?.onEnd)
        assertNull(repo.setOptions("gone") { it.copy(askFirst = true) })
        assertTrue(runCatching { repo.setOnEnd("a1", "later") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun automations_whatLaterStepsChangedIsKeptBesideTheFirst() = runTest {
        val repo = AutomationsRepository(db, clock)
        repo.add("{}", "אוטומציה", id = "a1")
        val end = """{"watch":"headphones","state":"disconnected"}"""
        suspend fun keep(step: String, builtin: String, args: String) =
            repo.keepRestores("a1", end, listOf(Triple(step, builtin, args)))
        assertTrue(keep("s1", "ringer.set", """{"mode":"normal"}"""))
        // The steps after a wait, and then the first one again before the end came.
        assertTrue(keep("s3", "torch.set", """{"state":"off"}"""))
        assertFalse(keep("s1", "ringer.set", """{"mode":"silent"}"""))
        assertEquals(listOf("s1", "s3"), repo.restores("a1").map { it.stepId })
        assertEquals("""{"mode":"normal"}""", repo.restores("a1").first().previous)
        assertEquals(1, repo.restoreEnds().size)
    }

    @Test
    fun automations_theEndOfOneLeavesWhatAnotherChangedAfterIt() = runTest {
        val repo = AutomationsRepository(db, clock)
        suspend fun keep(id: String, builtin: String, args: String) {
            if (repo.get(id) == null) repo.add("{}", "אוטומציה", id = id)
            repo.keepRestores(id, """{"at":"later"}""", listOf(Triple("$builtin $args", builtin, args)))
        }
        suspend fun taken(id: String) = repo.takeRestores(id).map { it.previous }

        // Quiet from eight to ten, and on vibration from nine to eleven.
        keep("a", "ringer.set", """{"mode":"normal","from":"silent"}""")
        keep("a", "torch.set", """{"state":"off"}""")
        keep("b", "ringer.set", """{"mode":"silent","from":"vibrate"}""")
        assertEquals("only the torch", listOf("""{"state":"off"}"""), taken("a"))
        assertEquals(listOf("""{"mode":"normal","from":"vibrate"}"""), taken("b"))
        assertEquals(emptyList<String>(), taken("b"))

        // The second one ends first, or alone.
        keep("a", "ringer.set", """{"mode":"normal","from":"silent"}""")
        keep("b", "ringer.set", """{"mode":"silent","from":"vibrate"}""")
        assertEquals(listOf("""{"mode":"silent","from":"vibrate"}"""), taken("b"))
        assertEquals(listOf("""{"mode":"normal","from":"silent"}"""), taken("a"))

        // It was put back by hand between them: that is what goes back.
        keep("a", "ringer.set", """{"mode":"vibrate","from":"silent"}""")
        keep("b", "ringer.set", """{"mode":"normal","from":"silent"}""")
        assertEquals(emptyList<String>(), taken("a"))
        assertEquals(listOf("""{"mode":"normal","from":"silent"}"""), taken("b"))

        // Two volumes are two things.
        keep("a", "volume.set", """{"level":80,"stream":"music"}""")
        keep("b", "volume.set", """{"level":50,"stream":"ring"}""")
        keep("c", "volume.set", """{"level":10,"stream":"music"}""")
        assertEquals(emptyList<String>(), taken("a"))
        assertEquals(listOf("""{"level":50,"stream":"ring"}"""), taken("b"))
        assertEquals(listOf("""{"level":80,"stream":"music"}"""), taken("c"))
    }

    @Test
    fun automations_oldRunsArePruned() = runTest {
        val repo = AutomationsRepository(db, clock)
        repo.add("{}", "אוטומציה", id = "a1")
        val day = 86_400_000L
        val old = AutomationRunEntry(automationId = "a1", firedAt = clock.millis() - 100 * day, outcome = "ran")
        repo.fired("a1", 1, old.firedAt, true, old, next = null)
        repo.fired("a1", 2, clock.millis(), true, old.copy(firedAt = clock.millis() - day), next = null)
        assertEquals(1, repo.deleteRunsOlderThan(90))
        assertEquals(1, repo.runs("a1").first().size)
    }

    @Test
    fun automations_aRunNeverTurnsOnAnAutomationTurnedOffWhileItRan() = runTest {
        val repo = AutomationsRepository(db, clock)
        repo.add("{}", "אוטומציה", id = "a1")
        repo.setEnabled("a1", false)
        val run = AutomationRunEntry(automationId = "a1", firedAt = clock.millis(), outcome = "ran")
        val after = repo.fired("a1", 1, clock.millis(), enabled = true, run, Arming(clock.millis() + 1, null, null))
        assertEquals(false, after?.enabled)
        assertNull(after?.nextAt)
        assertEquals(1, after?.runs)
    }

    @Test
    fun automations_aNameAndARunByHand() = runTest {
        val repo = AutomationsRepository(db, clock)
        val words = AutomationWords(
            title = "כל יום ב-23:00: נא לא להפריע: תדליק",
            whenText = "כל יום ב-23:00",
            thenText = "נא לא להפריע: תדליק",
            triggerTool = "trigger.time.at",
        )
        val saved = repo.add("{}", words, id = "a1")
        assertEquals("כל יום ב-23:00", saved.whenText)
        assertNull(saved.ifText)
        assertNull(saved.name)

        assertEquals("מצב לילה", repo.rename("a1", "  מצב לילה ")?.name)
        assertEquals("מצב לילה", repo.get("a1")?.name)
        assertNull("a blank name takes it away", repo.rename("a1", " ")?.name)
        assertNull(repo.rename("gone", "שם"))

        // A run by hand is recorded without touching the automation's state.
        val before = repo.get("a1")
        val run = AutomationRunEntry(automationId = "a1", firedAt = clock.millis(), outcome = "manual", say = "הדלקתי")
        assertTrue(repo.recordRun(run))
        assertEquals(before, repo.get("a1"))
        assertEquals(listOf("manual"), repo.runs("a1").first().map { it.outcome })
        assertEquals(false, repo.recordRun(run.copy(automationId = "gone")))
    }

    @Test
    fun notes_checklistLabelsAndReminder() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val reminders = RemindersRepository(db.reminders(), clock)
        val note = notes.create("שקשוקה", "", rows = rows("6 עגבניות", "4 ביצים", "בצל ושום"))
        assertTrue(note.checklist)
        assertEquals(listOf("6 עגבניות", "4 ביצים", "בצל ושום"), notes.items(note.id).map { it.text })

        // The rows are kept as the editor has them: in their order, new ones among them, without those that are gone.
        val (tomatoes, eggs, onion) = notes.items(note.id)
        val pepper = NoteItem(id = -1, noteId = 0, text = "פלפל אדום", done = true)
        val written = notes.write(note.id, "שקשוקה", "", "red", false, listOf(onion, pepper, tomatoes))
        assertEquals("red", written?.color)
        val rows = notes.items.first()[note.id]!!.sortedBy { it.position }
        assertEquals(listOf("בצל ושום", "פלפל אדום", "6 עגבניות"), rows.map { it.text })
        assertEquals(
            "the rows that were there are the same rows",
            listOf(onion.id, tomatoes.id),
            rows.map { it.id } - rows[1].id,
        )
        assertTrue(rows[1].done && rows[1].id > 0)
        assertTrue(eggs.id !in rows.map { it.id })

        notes.setLabels(note.id, listOf("מתכונים", " מתכונים ", "", "ארוחת ערב"))
        assertEquals(listOf("ארוחת ערב", "מתכונים"), notes.labels(note.id))
        assertEquals(mapOf(note.id to listOf("ארוחת ערב", "מתכונים")), notes.labels.first())

        val reminder = reminders.create("שקשוקה", Instant.parse("2026-12-17T16:00:00Z"))
        notes.setReminder(note.id, reminder.id)
        assertEquals(reminder.id, notes.get(note.id)!!.reminderId)
        reminders.delete(reminder.id)
        assertNull("deleting the reminder leaves the note without one", notes.get(note.id)!!.reminderId)

        // Not a checklist any more: the editor has put the rows in the body.
        notes.write(note.id, "שקשוקה", "בצל ושום\nפלפל אדום", null, false, rows = null)
        assertEquals(false, notes.get(note.id)!!.checklist)
        assertTrue(notes.items(note.id).isEmpty())

        notes.delete(note.id)
        assertTrue(notes.labels.first().isEmpty())
    }

    @Test
    fun notes_aRowIsCheckedAndTheNoteStaysInItsPlaceAmongTheOthers() = runTest {
        val note = NotesRepository(db.notes(), clock).create("לחופשה", "", rows = rows("מגבת", "קרם הגנה"))
        // Later, so that a note that was written again would be known by its time.
        val notes = NotesRepository(db.notes(), Clock.offset(clock, Duration.ofHours(1)))
        val towel = notes.items(note.id).first()
        notes.setDone(towel.id, true)
        assertEquals(listOf("קרם הגנה" to false, "מגבת" to true), notes.items(note.id).map { it.text to it.done })
        assertEquals(note, notes.get(note.id))
        notes.setDone(towel.id, false)
        assertEquals(listOf("מגבת" to false, "קרם הגנה" to false), notes.items(note.id).map { it.text to it.done })
    }

    @Test
    fun notes_aLineAddedToAChecklistIsARow() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create("לחופשה", "", rows = rows("מגבת"))
        assertEquals("", notes.append(note.id, " קרם הגנה ")?.body)
        assertEquals(listOf("מגבת", "קרם הגנה"), notes.items(note.id).map { it.text })
    }

    @Test
    fun notes_aCopySaysTheSameAndIsANoteOfItsOwn() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create(
            "לחופשה",
            "",
            "blue",
            pinned = true,
            rows = rows("מגבת", "כובע"),
            labels = listOf("טיולים"),
        )
        val copy = notes.copy(note.id)!!
        assertTrue(copy.id != note.id)
        assertEquals(listOf("לחופשה", "blue", false), listOf(copy.title, copy.color, copy.pinned))
        assertEquals(listOf("מגבת", "כובע"), notes.items(copy.id).map { it.text })
        assertEquals(listOf("טיולים"), notes.labels(copy.id))
        assertEquals(2, notes.items(note.id).size)
        assertNull(notes.copy(999))
    }

    @Test
    fun notes_thoseThatWerePutAwayAreOnlyFoundByASearch() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val old = notes.create("מתכון לעוגה", "קמח", pinned = true)
        val new = notes.create("מתכון לשקשוקה", "ביצים")
        notes.archive(listOf(old.id))
        assertEquals(listOf(new.id), notes.notes.first().map { it.id })
        assertEquals(listOf(old.id), notes.archived.first().map { it.id })
        assertEquals("the ids are of both", setOf(old.id, new.id), notes.ids.first().toSet())
        assertEquals("a note that is put away is not pinned", false, notes.get(old.id)?.pinned)
        assertEquals("and comes last", listOf(new.id, old.id), notes.search("מתכון").map { it.id })
        assertEquals(listOf(new.id), notes.search("").map { it.id })
        assertEquals(new.id, notes.latest()?.id)

        // Undo puts it back as it was.
        notes.putBack(listOf(old))
        assertEquals(old, notes.get(old.id))
        notes.archive(listOf(old.id))
        notes.unarchive(listOf(old.id))
        assertEquals(setOf(old.id, new.id), notes.notes.first().map { it.id }.toSet())
    }

    @Test
    fun notes_theTrashIsWhereNothingFindsThemForThirtyDays() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create("קוד לשער", "4521", rows = rows("אחורי"))
        val other = notes.create("אחר", "")
        notes.throwOut(listOf(note.id))
        assertEquals(listOf(other.id), notes.notes.first().map { it.id })
        assertEquals(listOf(note.id), notes.trashed.first().map { it.id })
        assertEquals(listOf(other.id), notes.ids.first())
        assertTrue(notes.search("קוד").isEmpty())
        assertNull(notes.findByTitle("קוד לשער"))

        notes.takeOut(listOf(note.id))
        assertEquals(note, notes.get(note.id))
        assertEquals("its rows stayed", 1, notes.items(note.id).size)

        notes.throwOut(listOf(note.id))
        NotesRepository(db.notes(), Clock.offset(clock, Duration.ofDays(29))).purge()
        assertEquals(1, notes.trashed.first().size)
        NotesRepository(db.notes(), Clock.offset(clock, Duration.ofDays(31))).purge()
        assertTrue(notes.trashed.first().isEmpty())
        assertNull(notes.get(note.id))

        notes.throwOut(listOf(other.id))
        notes.emptyTrash()
        assertNull(notes.get(other.id))
    }

    @Test
    fun notes_severalAreChangedAtOnce() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val (one, two, three) = listOf("א", "ב", "ג").map { notes.create(it, "") }
        val ids = listOf(one.id, two.id)
        val before = notes.get(ids)
        notes.setPinned(ids, true)
        notes.setColor(ids, "green")
        assertEquals(listOf(true, true, false), listOf(one, two, three).map { notes.get(it.id)!!.pinned })
        assertEquals(listOf("green", "green", null), listOf(one, two, three).map { notes.get(it.id)!!.color })
        notes.putBack(before)
        assertEquals(before, notes.get(ids))
    }

    @Test
    fun notes_whatWasWrittenSinceStaysWhenAChangeIsTakenBack() = runTest {
        val before = NotesRepository(db.notes(), clock).create("ישן", "")
        val notes = NotesRepository(db.notes(), Clock.offset(clock, Duration.ofSeconds(5)))
        notes.setColor(listOf(before.id), "green")
        notes.archive(listOf(before.id))
        val written = notes.write(before.id, "חדש", "שורה", "green", pinned = false)!!
        notes.putBack(listOf(before))
        assertEquals(written.copy(color = null, archivedAt = null), notes.get(before.id))
    }

    @Test
    fun notes_labelsAreRenamedAndDeletedOnEveryNote() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val (one, two) = listOf("א", "ב").map { notes.create(it, "") }
        notes.label(listOf(one.id, two.id), " עבודה ", on = true)
        notes.label(listOf(two.id), "דחוף", on = true)
        assertEquals(listOf("דחוף", "עבודה"), notes.labels(two.id).sorted())

        // To a name that a note has already: it has it once.
        notes.renameLabel("עבודה", "דחוף")
        assertEquals(mapOf(one.id to listOf("דחוף"), two.id to listOf("דחוף")), notes.labels.first())
        notes.label(listOf(one.id), "דחוף", on = false)
        assertEquals(mapOf(two.id to listOf("דחוף")), notes.labels.first())
        notes.deleteLabel("דחוף")
        assertTrue(notes.labels.first().isEmpty())
        assertEquals(2, notes.notes.first().size)
    }

    @Test
    fun notes_searchFindsWhatIsInTheRowsOfAChecklist() = runTest {
        val notes = NotesRepository(db.notes(), clock)
        val note = notes.create("לחופשה", "", rows = rows("קרם הגנה", "כובע רחב"))
        assertEquals(listOf(note.id), notes.search("קרם").map { it.id })
        assertEquals(listOf(note.id), notes.search("הכובע הרחב").map { it.id })
    }

    private fun rows(vararg texts: String) = texts.map { NoteItem(noteId = 0, text = it) }

    @Test
    fun hebrewText_listKeys() {
        assertEquals("קניות", HebrewText.listKey("רשימת הקניות"))
        assertEquals("קניות", HebrewText.listKey("רשימת קניות"))
        assertEquals("קניות", HebrewText.listKey("הקניות"))
        assertEquals("קניות", HebrewText.listDisplayName("רשימת הקניות"))
        assertEquals("שלום עולם", HebrewText.normalize("  שָׁלוֹם,   עולם! "))
    }
}
