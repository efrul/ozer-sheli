package io.github.efrul.ozersheli.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.efrul.ozersheli.data.db.ListsToNotes
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.FormerLists
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.model.SavedAutomation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Every schema version opens from the one before it with its data (docs/architecture.md §5). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), OzerDatabase::class.java)

    @Test
    fun version1To2_keepsRemindersAndAddsTheirMonthlyDay() {
        helper.createDatabase(NAME, 1).use { db ->
            db.execSQL(
                "INSERT INTO reminders (id, text, triggerAt, repeat, done, doneAt, createdAt) " +
                    "VALUES (7, 'לשלם שכירות', 1800000000000, 'MONTHLY', 0, NULL, 1700000000000)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 2, true).use { db ->
            db.query("SELECT text, triggerAt, repeat, dayOfMonth FROM reminders WHERE id = 7").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("לשלם שכירות", row.getString(0))
                assertEquals(1800000000000, row.getLong(1))
                assertEquals("MONTHLY", row.getString(2))
                assertTrue("an old reminder has no day yet", row.isNull(3))
            }
        }
    }

    @Test
    fun version2To3_keepsHistoryAndAddsHowItWasUnderstood() {
        helper.createDatabase(NAME, 2).use { db ->
            db.execSQL(
                "INSERT INTO history (id, text, source, outcome, toolId, say, createdAt) " +
                    "VALUES (3, 'תדליק פנס', 'voice', 'done', 'torch.set', 'הדלקתי את הפנס.', 1700000000000)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 3, true).use { db ->
            db.query("SELECT text, toolId, say, understood, score FROM history WHERE id = 3").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("תדליק פנס", row.getString(0))
                assertEquals("torch.set", row.getString(1))
                assertEquals("הדלקתי את הפנס.", row.getString(2))
                assertTrue("an old entry has no understanding", row.isNull(3) && row.isNull(4))
            }
        }
    }

    @Test
    fun version3To4_keepsTheDataAndAddsEmptyAutomations() {
        helper.createDatabase(NAME, 3).use { db ->
            db.execSQL(
                "INSERT INTO notes (id, title, body, color, pinned, createdAt, updatedAt) " +
                    "VALUES (3, 'מתכון', 'קמח', NULL, 1, 1700000000000, 1700000000000)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 4, true).use { db ->
            db.query("SELECT title, pinned FROM notes WHERE id = 3").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("מתכון", row.getString(0))
                assertEquals(1, row.getInt(1))
            }
            db.query("SELECT COUNT(*) FROM automations").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals(0, row.getInt(0))
            }
            db.execSQL(
                "INSERT INTO automations (id, title, plan, enabled, runs, createdAt, updatedAt) " +
                    "VALUES ('a', 'כל יום ב-07:00: פנס: תדליק', '{}', 1, 0, 1, 1)",
            )
            db.execSQL("INSERT INTO automation_runs (automationId, firedAt, outcome) VALUES ('a', 2, 'ran')")
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("DELETE FROM automations WHERE id = 'a'")
            db.query("SELECT COUNT(*) FROM automation_runs").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("runs go with their automation", 0, row.getInt(0))
            }
        }
    }

    @Test
    fun version4To5_keepsListItemsWithoutAQuantity() {
        helper.createDatabase(NAME, 4).use { db ->
            db.execSQL(
                "INSERT INTO lists (id, name, icon, pinned, position, createdAt) " +
                    "VALUES (1, 'קניות', NULL, 0, 0, 1700000000000)",
            )
            db.execSQL(
                "INSERT INTO list_items (id, listId, text, done, position, createdAt) " +
                    "VALUES (5, 1, 'חלב', 0, 0, 1700000000000)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 5, true).use { db ->
            db.query("SELECT text, quantity FROM list_items WHERE id = 5").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("חלב", row.getString(0))
                assertTrue("an old item has no quantity", row.isNull(1))
            }
            db.execSQL(
                "INSERT INTO list_items (listId, text, done, position, createdAt, quantity) " +
                    "VALUES (1, 'עגבניות', 0, 1, 1700000000000, '1 ק״ג')",
            )
            db.query("SELECT quantity FROM list_items WHERE text = 'עגבניות'").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("1 ק״ג", row.getString(0))
            }
        }
    }

    @Test
    fun version5To6_keepsAutomationsWithoutTheirPartsOrAName() {
        helper.createDatabase(NAME, 5).use { db ->
            db.execSQL(
                "INSERT INTO automations (id, title, plan, enabled, runs, createdAt, updatedAt) " +
                    "VALUES ('a', 'כל יום ב-07:00: פנס: תדליק', '{}', 1, 0, 1, 1)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 6, true).use { db ->
            val parts = "SELECT title, whenText, ifText, thenText, triggerTool, name FROM automations WHERE id = 'a'"
            db.query(parts).use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("כל יום ב-07:00: פנס: תדליק", row.getString(0))
                for (column in 1..5) assertTrue("an old automation has no parts and no name", row.isNull(column))
            }
        }
    }

    @Test
    fun version6To7_keepsTheDataAndAddsTheFieldsOf05() {
        helper.createDatabase(NAME, 6).use { db ->
            db.execSQL(
                "INSERT INTO reminders (id, text, triggerAt, repeat, done, doneAt, createdAt, dayOfMonth) " +
                    "VALUES (4, 'לשלם ארנונה', 1800000000000, 'MONTHLY', 0, NULL, 1700000000000, 15)",
            )
            db.execSQL(
                "INSERT INTO notes (id, title, body, color, pinned, createdAt, updatedAt) " +
                    "VALUES (3, 'מתכון', 'קמח', 'yellow', 1, 1700000000000, 1700000000001)",
            )
            db.execSQL(
                "INSERT INTO automations (id, title, plan, enabled, runs, createdAt, updatedAt, name) " +
                    "VALUES ('a', 'כשמחברים אוזניות: עוצמה: 7', '{}', 1, 2, 1, 1, 'אוזניות')",
            )
        }
        helper.runMigrationsAndValidate(NAME, 7, true).use { db ->
            db.query("SELECT title, body, color, pinned, updatedAt, checklist, reminderId FROM notes WHERE id = 3")
                .use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals("מתכון", row.getString(0))
                    assertEquals("קמח", row.getString(1))
                    assertEquals("yellow", row.getString(2))
                    assertEquals(1, row.getInt(3))
                    assertEquals(1700000000001, row.getLong(4))
                    assertEquals("an old note is not a checklist", 0, row.getInt(5))
                    assertTrue("an old note has no reminder", row.isNull(6))
                }
            db.query(
                "SELECT text, repeat, dayOfMonth, priority, hebrewDay, hebrewMonth, hebrewRule FROM reminders WHERE id = 4",
            ).use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("לשלם ארנונה", row.getString(0))
                assertEquals("MONTHLY", row.getString(1))
                assertEquals(15, row.getInt(2))
                assertEquals("an old reminder has the normal priority", 0, row.getInt(3))
                for (column in 4..6) assertTrue("an old reminder has no Hebrew date", row.isNull(column))
            }
            db.query("SELECT name, runs, onEnd, notifyAfterRun, askFirst FROM automations WHERE id = 'a'").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("אוזניות", row.getString(0))
                assertEquals(2, row.getInt(1))
                assertEquals("an old automation keeps what it changed", "keep", row.getString(2))
                assertEquals("it still shows the notification after it runs", 1, row.getInt(3))
                assertEquals(0, row.getInt(4))
            }

            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("UPDATE notes SET checklist = 1, reminderId = 4 WHERE id = 3")
            db.execSQL("INSERT INTO note_items (noteId, text, done, position) VALUES (3, 'סוכר', 0, 0)")
            db.execSQL("INSERT INTO note_labels (noteId, label) VALUES (3, 'מתכונים')")
            db.execSQL(
                "INSERT INTO automation_restores (automationId, stepId, toolId, previous, savedAt) " +
                    "VALUES ('a', 's1', 'volume.set', '{\"level\": 3}', 2)",
            )
            db.execSQL(
                "INSERT INTO actions (id, name, icon, kind, target, automationId, showWhen, places, position, " +
                    "createdAt, updatedAt) VALUES ('x', 'אוזניות', 'headphones', 'run_plan', NULL, 'a', NULL, " +
                    "'home,widget', 0, 1, 1)",
            )
            db.execSQL(
                "INSERT INTO events (title, startAt, endAt, allDay, repeat, dateBasis, hebrewDay, hebrewMonth, " +
                    "hebrewYear, hebrewRule, location, note, reminders, createdAt, updatedAt) VALUES ('חתונה', " +
                    "1800000000000, NULL, 0, 'HEBREW_YEARLY', 'hebrew', 26, 10, 5787, NULL, 'אולם', NULL, " +
                    "'1440', 1, 1)",
            )

            db.execSQL("DELETE FROM reminders WHERE id = 4")
            db.query("SELECT reminderId FROM notes WHERE id = 3").use { row ->
                assertTrue(row.moveToFirst())
                assertTrue("deleting the reminder leaves the note without one", row.isNull(0))
            }
            db.execSQL("DELETE FROM automations WHERE id = 'a'")
            assertEquals("restores go with their automation", 0, count(db, "automation_restores"))
            assertEquals("an action's steps go with it", 0, count(db, "actions"))
            db.execSQL("DELETE FROM notes WHERE id = 3")
            assertEquals("rows go with their note", 0, count(db, "note_items"))
            assertEquals("labels go with their note", 0, count(db, "note_labels"))
            assertEquals(1, count(db, "events"))
        }
    }

    @Test
    fun version7To8_keepsRemindersAndEventsWithoutAWayToAlert() {
        helper.createDatabase(NAME, 7).use { db ->
            db.execSQL(
                "INSERT INTO reminders (id, text, triggerAt, repeat, done, createdAt, priority) " +
                    "VALUES (4, 'לשלם ארנונה', 1800000000000, 'NONE', 0, 1700000000000, 1)",
            )
            db.execSQL(
                "INSERT INTO events (id, title, startAt, allDay, repeat, dateBasis, reminders, createdAt, updatedAt) " +
                    "VALUES (2, 'חתונה', 1800000000000, 0, 'NONE', 'gregorian', '1440,30', 1, 1)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 8, true).use { db ->
            db.query("SELECT text, priority, alertStyle FROM reminders WHERE id = 4").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("לשלם ארנונה", row.getString(0))
                assertEquals(1, row.getInt(1))
                assertTrue("an old reminder comes as the settings say", row.isNull(2))
            }
            db.query("SELECT title, reminders, alertStyle FROM events WHERE id = 2").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("חתונה", row.getString(0))
                assertEquals("1440,30", row.getString(1))
                assertTrue("so do an old event's alerts", row.isNull(2))
            }
        }
    }

    @Test
    fun version8To9_keepsNotesWhereTheyWere() {
        helper.createDatabase(NAME, 8).use { db ->
            db.execSQL(
                "INSERT INTO notes (id, title, body, color, pinned, createdAt, updatedAt, checklist) " +
                    "VALUES (3, 'לחופשה', '', 'blue', 1, 1700000000000, 1700000000001, 1)",
            )
            db.execSQL("INSERT INTO note_items (noteId, text, done, position) VALUES (3, 'מגבת', 1, 0)")
        }
        helper.runMigrationsAndValidate(NAME, 9, true).use { db ->
            db.query("SELECT title, pinned, checklist, archivedAt, deletedAt FROM notes WHERE id = 3").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("לחופשה", row.getString(0))
                assertEquals(1, row.getInt(1))
                assertEquals(1, row.getInt(2))
                assertTrue("an old note is not in the archive, nor in the trash", row.isNull(3) && row.isNull(4))
            }
            assertEquals(1, count(db, "note_items"))
        }
    }

    // Every version a phone can have opens as the last one, with its data: one test each, so the CI log names them.

    @Test
    fun version1ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 1)

    @Test
    fun version2ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 2)

    @Test
    fun version3ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 3)

    @Test
    fun version4ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 4)

    @Test
    fun version5ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 5)

    @Test
    fun version6ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 6)

    @Test
    fun version7ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 7)

    @Test
    fun version8ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 8)

    @Test
    fun version9ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 9)

    @Test
    fun version10ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 10)

    @Test
    fun version11ToTheLast_keepsItsData() = opensAsTheLastWithItsData(from = 11)

    /** Notes, reminders, lists and history, and from version 4 an automation with a run, all kept at [LAST]. */
    private fun opensAsTheLastWithItsData(from: Int) {
        run {
            val name = "migration-from-$from.db"
            helper.createDatabase(name, from).use { db ->
                db.execSQL(
                    "INSERT INTO notes (id, title, body, color, pinned, createdAt, updatedAt) " +
                        "VALUES (1, 'פתק $from', 'גוף', NULL, 0, 1700000000000, 1700000000000)",
                )
                db.execSQL(
                    "INSERT INTO reminders (id, text, triggerAt, repeat, done, doneAt, createdAt) " +
                        "VALUES (1, 'תזכורת $from', 1800000000000, 'WEEKLY', 0, NULL, 1700000000000)",
                )
                db.execSQL(
                    "INSERT INTO lists (id, name, icon, pinned, position, createdAt) " +
                        "VALUES (1, 'קניות', NULL, 1, 0, 1700000000000)",
                )
                db.execSQL(
                    "INSERT INTO list_items (id, listId, text, done, position, createdAt) " +
                        "VALUES (1, 1, 'לחם', 1, 0, 1700000000000)",
                )
                db.execSQL(
                    "INSERT INTO history (id, text, source, outcome, toolId, say, createdAt) " +
                        "VALUES (1, 'מה השעה', 'typed', 'done', 'clock.now', 'עכשיו 10:00.', 1700000000000)",
                )
                if (from >= 4) {
                    db.execSQL(
                        "INSERT INTO automations (id, title, plan, enabled, runs, createdAt, updatedAt) " +
                            "VALUES ('a', 'כל יום ב-07:00: פנס: תדליק', '{\"v\": 1}', 0, 5, 1, 1)",
                    )
                    db.execSQL("INSERT INTO automation_runs (automationId, firedAt, outcome) VALUES ('a', 2, 'ran')")
                }
            }
            helper.runMigrationsAndValidate(name, LAST, true, ListsToNotes).use { db ->
                db.query("SELECT title, checklist FROM notes WHERE id = 1").use { row ->
                    assertTrue("from $from", row.moveToFirst())
                    assertEquals("פתק $from", row.getString(0))
                    assertEquals(0, row.getInt(1))
                }
                db.query("SELECT text, repeat, triggerAt, priority FROM reminders WHERE id = 1").use { row ->
                    assertTrue("from $from", row.moveToFirst())
                    assertEquals("תזכורת $from", row.getString(0))
                    assertEquals("WEEKLY", row.getString(1))
                    assertEquals(1800000000000, row.getLong(2))
                    assertEquals(0, row.getInt(3))
                }
                db.query(
                    "SELECT n.title, i.text, i.done FROM note_items i JOIN notes n ON n.id = i.noteId",
                ).use { row ->
                    assertTrue("from $from", row.moveToFirst())
                    assertEquals("קניות", row.getString(0))
                    assertEquals("לחם", row.getString(1))
                    assertEquals(1, row.getInt(2))
                }
                db.query("SELECT text, say FROM history WHERE id = 1").use { row ->
                    assertTrue("from $from", row.moveToFirst())
                    assertEquals("מה השעה", row.getString(0))
                    assertEquals("עכשיו 10:00.", row.getString(1))
                }
                if (from >= 4) {
                    db.query("SELECT plan, enabled, runs, onEnd FROM automations WHERE id = 'a'").use { row ->
                        assertTrue("from $from", row.moveToFirst())
                        assertEquals("{\"v\": 1}", row.getString(0))
                        assertEquals(0, row.getInt(1))
                        assertEquals(5, row.getInt(2))
                        assertEquals("keep", row.getString(3))
                    }
                    assertEquals("from $from", 1, count(db, "automation_runs"))
                }
            }
        }
    }

    /**
     * An update from 0.5.0-beta.1 (version 7) to this version, as the phone does it: Room itself opens the database,
     * with something in every table that 0.5.0-beta.1 could write, and the app's own queries read all of it.
     */
    @Test
    fun theDatabaseOf050Beta1OpensInRoomWithEverythingInIt() = runTest {
        helper.createDatabase(BETA_1, 7).use { db ->
            db.execSQL(
                "INSERT INTO reminders (id, text, triggerAt, repeat, done, createdAt, priority, hebrewDay, " +
                    "hebrewMonth, hebrewRule) VALUES (4, 'יום הולדת לסבתא', 1800000000000, 'HEBREW_YEARLY', 0, " +
                    "1700000000000, 1, 14, 12, 'ADAR_II')",
            )
            db.execSQL(
                "INSERT INTO notes (id, title, body, color, pinned, createdAt, updatedAt, checklist, reminderId) " +
                    "VALUES (3, 'לחופשה', '', 'blue', 1, 1700000000000, 1700000000001, 1, 4)",
            )
            db.execSQL(
                "INSERT INTO note_items (noteId, text, done, position) VALUES (3, 'מגבת', 1, 1), (3, 'כובע', 0, 0)",
            )
            db.execSQL("INSERT INTO note_labels (noteId, label) VALUES (3, 'נסיעות')")
            db.execSQL(
                "INSERT INTO lists (id, name, pinned, position, createdAt) VALUES (1, 'קניות', 1, 0, 1700000000000)",
            )
            db.execSQL(
                "INSERT INTO list_items (id, listId, text, done, position, createdAt, quantity) " +
                    "VALUES (5, 1, 'עגבניות', 0, 0, 1700000000000, '1 ק״ג')",
            )
            db.execSQL(
                "INSERT INTO history (id, text, source, outcome, toolId, say, createdAt, understood, score) " +
                    "VALUES (1, 'מה השעה', 'typed', 'done', 'clock.now', 'עכשיו 10:00.', 1700000000000, 'השעה', 0.97)",
            )
            db.execSQL(
                "INSERT INTO automations (id, title, plan, enabled, runs, createdAt, updatedAt, name, onEnd, " +
                    "notifyAfterRun, askFirst) VALUES ('a', 'כשמחברים אוזניות: עוצמה: 7', '{\"v\": 1}', 1, 2, 1, 1, " +
                    "'אוזניות', 'restore', 0, 1)",
            )
            db.execSQL("INSERT INTO automation_runs (automationId, firedAt, outcome) VALUES ('a', 2, 'ran')")
            db.execSQL(
                "INSERT INTO automation_restores (automationId, stepId, toolId, previous, savedAt) " +
                    "VALUES ('a', 's1', 'volume.set', '{\"level\": 3}', 2)",
            )
            db.execSQL(
                "INSERT INTO actions (id, name, icon, kind, target, places, position, createdAt, updatedAt) " +
                    "VALUES ('x', 'זמנים', 'sunny', 'open_screen', '{\"screen\": \"zmanim\"}', 'home', 0, 1, 1)",
            )
            db.execSQL(
                "INSERT INTO events (id, title, startAt, allDay, repeat, dateBasis, hebrewDay, hebrewMonth, " +
                    "hebrewYear, location, reminders, createdAt, updatedAt) VALUES (2, 'חתונה', 1800000000000, 0, " +
                    "'NONE', 'hebrew', 26, 10, 5787, 'אולם', '1440,30', 1, 1)",
            )
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(context, OzerDatabase::class.java, BETA_1).addMigrations(ListsToNotes).build()
        try {
            val note = db.notes().get(3)!!
            assertEquals("לחופשה", note.title)
            assertTrue(note.pinned && note.checklist && note.archivedAt == null && note.deletedAt == null)
            assertEquals(4L, note.reminderId)
            assertEquals(listOf("כובע" to false, "מגבת" to true), db.notes().items(3).map { it.text to it.done })
            assertEquals(listOf("נסיעות"), db.notes().labels(3))
            val reminder = db.reminders().pending().single()
            assertEquals(ReminderRepeat.HEBREW_YEARLY, reminder.repeat)
            assertEquals(listOf(14, 12, "ADAR_II"), reminder.run { listOf(hebrewDay, hebrewMonth, hebrewRule) })
            assertEquals(Reminder.PRIORITY_HIGH, reminder.priority)
            assertNull(reminder.alertStyle)
            assertEquals("1 ק״ג", db.lists().items(FormerLists.noteId(1)).single().quantity)
            assertEquals("השעה", db.history().last()?.understood)
            val automation = db.automations().get("a")!!
            assertEquals("אוזניות", automation.name)
            assertEquals(SavedAutomation.END_RESTORE, automation.onEnd)
            assertEquals(false to true, automation.notifyAfterRun to automation.askFirst)
            assertEquals("ran", db.automations().observeRuns("a", 5).first().single().outcome)
            assertEquals(1, count(db.openHelper.readableDatabase, "automation_restores"))
            assertEquals("זמנים", db.actions().observeAll().first().single().name)
            val event = db.events().get(2)!!
            assertEquals(listOf("חתונה", 5787, "אולם"), event.run { listOf(title, hebrewYear, location) })
            assertEquals(listOf(1440, 30), event.alerts)
            assertNull(event.alertStyle)
        } finally {
            db.close()
        }
    }

    @Test
    fun version9To10_keepsTheDataAndAddsEmptySynagogues() = runTest {
        helper.createDatabase(NAME, 9).use { db ->
            db.execSQL(
                "INSERT INTO notes (id, title, body, pinned, createdAt, updatedAt, checklist, archivedAt) " +
                    "VALUES (3, 'מתכון', 'קמח', 1, 1700000000000, 1700000000000, 0, 1700000000001)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 10, true).use { db ->
            assertEquals(1, count(db, "notes"))
            assertEquals(0, count(db, "shuls") + count(db, "minyanim"))
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("INSERT INTO shuls (id, name, createdAt, updatedAt) VALUES (1, 'אוהל משה', 1, 1)")
            db.execSQL("INSERT INTO minyanim (shulId, prayer, zman, `offset`) VALUES (1, 'mincha', 'sunset', -20)")
            db.query("SELECT days, minute, remindBefore FROM minyanim").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("every day, without being asked", "", row.getString(0))
                assertTrue("by a zman and without a reminder", row.isNull(1) && row.isNull(2))
            }
            db.execSQL("DELETE FROM shuls WHERE id = 1")
            assertEquals("the prayers go with their synagogue", 0, count(db, "minyanim"))
        }
    }

    @Test
    fun version10To11_keepsTheSynagoguesWithoutAPlace() = runTest {
        helper.createDatabase(NAME, 10).use { db ->
            db.execSQL("INSERT INTO shuls (id, name, address, createdAt, updatedAt) VALUES (1, 'אוהל משה', 'א', 1, 1)")
            db.execSQL("INSERT INTO minyanim (shulId, prayer, zman, `offset`) VALUES (1, 'mincha', 'sunset', -20)")
        }
        helper.runMigrationsAndValidate(NAME, 11, true).use { db ->
            assertEquals(1, count(db, "minyanim"))
            db.query("SELECT name, address, area, latitude, longitude FROM shuls").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("אוהל משה", row.getString(0))
                assertEquals("א", row.getString(1))
                assertTrue((2..4).all(row::isNull))
            }
        }
    }

    @Test
    fun version11To12_everyListIsAChecklistNoteWithAllOfItsItems() = runTest {
        helper.createDatabase(NAME, 11).use { db ->
            db.execSQL(
                "INSERT INTO notes (id, title, body, pinned, createdAt, updatedAt, checklist) " +
                    "VALUES (1, 'קניות', 'קמח', 1, 1700000000000, 1700000000000, 0), " +
                    "(3, 'לחופשה', '', 0, 1700000000000, 1700000000000, 1)",
            )
            db.execSQL("INSERT INTO note_items (id, noteId, text, done, position) VALUES (8, 3, 'כובע', 1, 0)")
            db.execSQL("INSERT INTO note_labels (noteId, label) VALUES (3, 'נסיעות')")
            // The same number as a note has, and a list with nothing in it.
            db.execSQL(
                "INSERT INTO lists (id, name, icon, pinned, position, createdAt) " +
                    "VALUES (1, 'קניות', 'cart', 0, 0, 1700000000000), (4, 'סידורים', NULL, 1, 1, 1700000000500)",
            )
            db.execSQL(
                "INSERT INTO list_items (id, listId, text, done, position, createdAt, quantity) " +
                    "VALUES (8, 1, 'חלב', 0, 2, 1700000000001, '×2'), (9, 1, 'לחם', 1, 0, 1700000000002, NULL), " +
                    "(12, 1, 'ביצים', 0, 1, 1700000000009, '12')",
            )
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        helper.runMigrationsAndValidate(NAME, 12, true, ListsToNotes).close()
        val db = Room.databaseBuilder(context, OzerDatabase::class.java, NAME).build()
        try {
            val lists = db.lists().allLists()
            val shopping = FormerLists.noteId(1)
            assertEquals(
                listOf(FormerLists.noteId(4) to "סידורים", 3L to "לחופשה", shopping to "קניות"),
                lists.map {
                    it.id to
                        it.name
                },
            )
            assertEquals(listOf(true, false, false), lists.map { it.pinned })
            assertEquals("written when the last item was added", 1700000000009, lists.last().updatedAt)
            val items = db.lists().getWithItems(shopping)!!.items.sortedBy { it.position }
            assertEquals(listOf("לחם", "ביצים", "חלב"), items.map { it.text })
            assertEquals(listOf(true, false, false), items.map { it.done })
            assertEquals(listOf(null, "12", "×2"), items.map { it.quantity })
            assertEquals(listOf(1700000000002, 1700000000009, 1700000000001), items.map { it.createdAt })
            assertTrue(db.lists().getWithItems(FormerLists.noteId(4))!!.items.isEmpty())
            // The notes that were there are as they were.
            assertEquals("קמח", db.notes().get(1)!!.body)
            assertEquals(listOf(8L to "כובע"), db.notes().items(3).map { it.id to it.text })
            assertEquals(listOf("נסיעות"), db.notes().labels(3))
            assertEquals(4, count(db.openHelper.readableDatabase, "notes"))
            assertEquals(4, count(db.openHelper.readableDatabase, "note_items"))
            val names = "SELECT name FROM sqlite_master WHERE name LIKE '%list%'"
            db.openHelper.readableDatabase.query(names).use { assertEquals(0, it.count) }
        } finally {
            db.close()
        }
    }

    /** The database the app opens, from the last version's schema, with the entities' defaults. */
    @Test
    fun theLastVersionOpensInRoom() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        helper.createDatabase(NAME, LAST).close()
        val db = Room.databaseBuilder(context, OzerDatabase::class.java, NAME).allowMainThreadQueries().build()
        try {
            assertEquals(LAST, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    private fun count(db: SupportSQLiteDatabase, table: String): Int = db.query("SELECT COUNT(*) FROM $table").use {
        it.moveToFirst()
        it.getInt(0)
    }

    private companion object {
        const val NAME = "migration-test.db"
        const val BETA_1 = "migration-0.5.0-beta.1.db"
        const val LAST = 12
    }
}
