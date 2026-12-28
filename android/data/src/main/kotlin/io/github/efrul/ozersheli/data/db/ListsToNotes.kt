package io.github.efrul.ozersheli.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.efrul.ozersheli.data.model.FormerLists

/**
 * From version 11 to 12: every list becomes a note that is a checklist, after the notes there are, with its name as the
 * title, its items in their order, checked or not, their quantities, and its pin ([FormerLists] says which note). It
 * counts as written when the last item was added. Room runs it in one transaction: all of it, or the phone stays with
 * version 11.
 */
internal object ListsToNotes : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `note_items` ADD COLUMN `quantity` TEXT")
        db.execSQL("ALTER TABLE `note_items` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
        val before = count(db, "note_items")
        db.execSQL(
            "INSERT INTO `notes` (`id`, `title`, `body`, `pinned`, `createdAt`, `updatedAt`, `checklist`) " +
                "SELECT ${FormerLists.FIRST} + `id`, `name`, '', `pinned`, `createdAt`, MAX(`createdAt`, " +
                "COALESCE((SELECT MAX(i.`createdAt`) FROM `list_items` i WHERE i.`listId` = `lists`.`id`), 0)), 1 " +
                "FROM `lists` ORDER BY `position`, `id`",
        )
        db.execSQL(
            "INSERT INTO `note_items` (`noteId`, `text`, `done`, `position`, `quantity`, `createdAt`) " +
                "SELECT ${FormerLists.FIRST} + `listId`, `text`, `done`, `position`, `quantity`, `createdAt` " +
                "FROM `list_items` ORDER BY `listId`, `position`, `id`",
        )
        // Nothing is dropped before all of it is in its new place.
        val moved = count(db, "note_items") - before
        check(moved == count(db, "list_items")) { "$moved items moved" }
        db.execSQL("DROP TABLE `list_items`")
        db.execSQL("DROP TABLE `lists`")
    }

    private fun count(db: SupportSQLiteDatabase, table: String): Long =
        db.query("SELECT COUNT(*) FROM `$table`").use { if (it.moveToFirst()) it.getLong(0) else 0 }
}
