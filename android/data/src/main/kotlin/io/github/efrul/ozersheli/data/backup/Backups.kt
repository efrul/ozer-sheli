package io.github.efrul.ozersheli.data.backup

import android.database.Cursor
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.efrul.ozersheli.data.db.OzerDatabase
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Clock

/**
 * Makes a [Backup] of the database, the settings and the NFC tags, and puts one back (docs/platform/backup.md).
 *
 * The tables are read as they are, whatever they are: one that a later version of the database adds is in the backup
 * with nothing to write here. Rows go back by the names of their columns, so a backup of an older version fits too: what
 * it does not have gets its default, and where the table has none, 0 or an empty text.
 */
class Backups(
    private val database: OzerDatabase,
    private val settings: DataStore<Preferences>,
    private val clock: Clock,
    private val app: String,
    private val nfcTags: NfcTagNames,
) {
    /** The names that the user's automations call NFC tags by, which are kept beside the database, by the tags' ids. */
    interface NfcTagNames {
        /** Those that an automation still calls. */
        suspend fun names(): Map<String, String>

        /** [names] in place of all that there are. */
        fun replace(names: Map<String, String>)
    }

    /** What there is now. */
    suspend fun make(): Backup {
        val saved = settings.data.first()
        val tags = nfcTags.names()
        val tables = database.withTransaction {
            val db = database.openHelper.writableDatabase
            tables(db).associateWith { rows(db, it) }
        }
        return Backup(
            buildJsonObject {
                put(Backup.FORMAT_KEY, Backup.FORMAT)
                put(Backup.APP, app)
                put(Backup.MADE, clock.instant().toString())
                put(Backup.DATABASE, OzerDatabase.VERSION)
                put(Backup.TABLES, JsonObject(tables))
                put(Backup.SETTINGS, settingsOf(saved))
                putJsonObject(Backup.NFC_TAGS) { tags.toSortedMap().forEach { (id, name) -> put(id, name) } }
            },
        )
    }

    /**
     * What is in [backup] in place of what there is now. All of it or nothing: when a row does not fit, or the settings
     * can't be written, nothing changes and this throws. What belongs to this phone and not to the user stays as it is
     * ([OF_THE_PHONE]).
     */
    suspend fun restore(backup: Backup) {
        database.withTransaction {
            val db = database.openHelper.writableDatabase
            // The rows of a table may point to rows of one that is filled later.
            db.execSQL("PRAGMA defer_foreign_keys = TRUE")
            val replaced = tables(db).filter { it in backup.tables }
            // They would go with their automations, and they are of this phone.
            val waiting = if (AUTOMATIONS in replaced) rows(db, RESTORES) else JsonArray(emptyList())
            replaced.forEach { db.execSQL("DELETE FROM `$it`") }
            for (table in replaced) {
                val columns = columns(db, table)
                for (row in backup.tables.getValue(table)) {
                    insert(db, table, columns.filter { it.name in row || it.missing != null }, row)
                }
            }
            keepRestores(db, waiting)
            // The commit would find it too, and leave the transaction open: Android does not roll such a one back.
            db.query("PRAGMA foreign_key_check").use {
                check(!it.moveToFirst()) { "a row of ${it.getString(0)} points at nothing" }
            }
            // Last, and before the commit: where the settings can't be written, the tables go back too.
            backup.settings?.let { from -> settings.edit { putSettings(it, from) } }
        }
        // They go by names and not by rows, so those of here stay right for a file that has none.
        backup.nfcTags?.let(nfcTags::replace)
    }

    /** Puts back the rows of [RESTORES] whose automation came back too: at its end, the phone is as it was. */
    private fun keepRestores(db: SupportSQLiteDatabase, waiting: JsonArray) {
        val columns = columns(db, RESTORES)
        for (row in waiting.filterIsInstance<JsonObject>()) {
            val of = row["automationId"].asPrimitive()?.contentOrNull ?: continue
            val back = db.query("SELECT 1 FROM $AUTOMATIONS WHERE id = ?", arrayOf(of)).use { it.moveToFirst() }
            if (back) insert(db, RESTORES, columns.filter { it.name in row }, row)
        }
    }

    private fun tables(db: SupportSQLiteDatabase): List<String> =
        db.query("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").use { found ->
            buildList { while (found.moveToNext()) add(found.getString(0)) }
        }.filterNot { it.startsWith("sqlite_") || it in NOT_DATA }

    /** A column, and what it gets when a backup does not have it; null when the table itself knows. */
    private class Column(val name: String, val missing: Any?)

    private fun columns(db: SupportSQLiteDatabase, table: String): List<Column> =
        db.query("PRAGMA table_info(`$table`)").use { found ->
            val name = found.getColumnIndexOrThrow("name")
            val type = found.getColumnIndexOrThrow("type")
            val required = found.getColumnIndexOrThrow("notnull")
            val default = found.getColumnIndexOrThrow("dflt_value")
            val key = found.getColumnIndexOrThrow("pk")
            buildList {
                while (found.moveToNext()) {
                    val needed = found.getInt(required) == 1 && found.isNull(default) && found.getInt(key) == 0
                    val empty: Any = if (found.getString(type) == "TEXT") "" else 0L
                    add(Column(found.getString(name), empty.takeIf { needed }))
                }
            }
        }

    private fun rows(db: SupportSQLiteDatabase, table: String): JsonArray = db.query("SELECT * FROM `$table`").use {
        buildJsonArray {
            while (it.moveToNext()) {
                add(JsonObject((0 until it.columnCount).associate { i -> it.getColumnName(i) to value(it, i) }))
            }
        }
    }

    private fun value(row: Cursor, column: Int): JsonElement = when (row.getType(column)) {
        Cursor.FIELD_TYPE_NULL -> JsonNull

        Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(row.getLong(column))

        Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(row.getDouble(column))

        Cursor.FIELD_TYPE_BLOB ->
            JsonObject(mapOf(BYTES to JsonPrimitive(Base64.encodeToString(row.getBlob(column), Base64.NO_WRAP))))

        else -> JsonPrimitive(row.getString(column))
    }

    private fun insert(db: SupportSQLiteDatabase, table: String, columns: List<Column>, row: JsonObject) {
        if (columns.isEmpty()) return
        val names = columns.joinToString { "`${it.name}`" }
        val places = columns.joinToString { "?" }
        val values = columns.map { if (it.name in row) bound(row.getValue(it.name)) else it.missing }
        db.execSQL("INSERT INTO `$table` ($names) VALUES ($places)", values.toTypedArray())
    }

    private fun bound(value: JsonElement): Any? = when {
        value is JsonNull -> null
        value is JsonObject -> Base64.decode(value[BYTES].asPrimitive()?.contentOrNull.orEmpty(), Base64.NO_WRAP)
        value !is JsonPrimitive -> error("not a value of a column")
        value.isString -> value.content
        else -> value.longOrNull ?: value.doubleOrNull ?: error("not a number")
    }

    private fun settingsOf(saved: Preferences): JsonObject = JsonObject(
        saved.asMap().entries.filterNot { (key, _) -> ofThePhone(key.name) }.sortedBy { (key, _) -> key.name }
            .mapNotNull { (key, value) -> settingOf(value)?.let { key.name to it } }.toMap(),
    )

    private fun settingOf(value: Any): JsonObject? {
        val (type, written) = when (value) {
            is Boolean -> "boolean" to JsonPrimitive(value)
            is Int -> "int" to JsonPrimitive(value)
            is Long -> "long" to JsonPrimitive(value)
            is Float -> "float" to JsonPrimitive(value)
            is Double -> "double" to JsonPrimitive(value)
            is String -> "string" to JsonPrimitive(value)
            is Set<*> -> "strings" to JsonArray(value.map { JsonPrimitive(it.toString()) })
            else -> return null
        }
        return JsonObject(mapOf(type to written))
    }

    private fun putSettings(to: MutablePreferences, from: JsonObject) {
        to.asMap().keys.filterNot { ofThePhone(it.name) }.forEach { to.remove(it) }
        for ((name, setting) in from) {
            if (ofThePhone(name)) continue
            val (type, value) = (setting as? JsonObject)?.entries?.singleOrNull() ?: continue
            val one = value.asPrimitive()
            when (type) {
                "boolean" -> one?.booleanOrNull?.let { to[booleanPreferencesKey(name)] = it }

                "int" -> one?.intOrNull?.let { to[intPreferencesKey(name)] = it }

                "long" -> one?.longOrNull?.let { to[longPreferencesKey(name)] = it }

                "float" -> one?.floatOrNull?.let { to[floatPreferencesKey(name)] = it }

                "double" -> one?.doubleOrNull?.let { to[doublePreferencesKey(name)] = it }

                "string" -> one?.contentOrNull?.let { to[stringPreferencesKey(name)] = it }

                "strings" -> (value as? JsonArray)?.let { all ->
                    to[stringSetPreferencesKey(name)] = all.mapNotNull { it.asPrimitive()?.contentOrNull }.toSet()
                }
            }
        }
    }

    private fun JsonElement?.asPrimitive(): JsonPrimitive? = this as? JsonPrimitive

    private companion object {
        const val BYTES = "base64"
        const val AUTOMATIONS = "automations"

        /** What an automation has to put back on this phone when it ends. */
        const val RESTORES = "automation_restores"

        /** Room's own, Android's, and [RESTORES]. */
        val NOT_DATA = setOf("room_master_table", "android_metadata", RESTORES)

        /**
         * Settings that a file does not change: root, which is given on each phone by hand (ADR-0017), where updates
         * come from, what this installation already showed, and the Wikipedia file, whose permission is of this phone.
         */
        val OF_THE_PHONE =
            listOf("device.root_actions", "updates.", "changelog.", "settings.stop_warning_hidden", "wiki.")

        fun ofThePhone(name: String): Boolean = OF_THE_PHONE.any(name::startsWith)
    }
}
