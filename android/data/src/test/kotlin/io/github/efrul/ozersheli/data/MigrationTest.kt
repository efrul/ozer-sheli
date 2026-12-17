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

    private companion object {
        const val NAME = "migration-test.db"
    }
}
