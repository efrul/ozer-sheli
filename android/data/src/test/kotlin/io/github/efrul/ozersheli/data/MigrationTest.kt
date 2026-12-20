package io.github.efrul.ozersheli.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.efrul.ozersheli.data.db.OzerDatabase
import org.junit.Assert.assertEquals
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

    private companion object {
        const val NAME = "migration-test.db"
    }
}
