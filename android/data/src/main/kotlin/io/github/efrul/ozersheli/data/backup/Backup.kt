package io.github.efrul.ozersheli.data.backup

import io.github.efrul.ozersheli.data.db.OzerDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Everything that the user made in the app, in one JSON file: `ozer-backup/1` (docs/platform/backup.md). [Backups] makes
 * one and puts it back.
 */
class Backup internal constructor(internal val content: JsonObject) {
    /** When it was made; null when the file does not say. */
    val madeAt: Instant? = try {
        content[MADE].text()?.let(Instant::parse)
    } catch (_: DateTimeParseException) {
        null
    }

    /** The version of the database that it was made from. */
    internal val database: Int = (content[DATABASE] as? JsonPrimitive)?.intOrNull ?: 0

    internal val tables: Map<String, List<JsonObject>> = (content[TABLES] as? JsonObject).orEmpty()
        .mapValues { (_, rows) -> (rows as? JsonArray).orEmpty().filterIsInstance<JsonObject>() }
        .let(::withListsAsNotes)

    internal val settings: JsonObject? = content[SETTINGS] as? JsonObject

    /** The names of the NFC tags, by their ids; null in a file from before they were in it. */
    internal val nfcTags: Map<String, String>? = (content[NFC_TAGS] as? JsonObject)
        ?.mapNotNull { (id, name) -> name.text()?.let { id to it } }?.toMap()

    /** The notes that are not lists, and those that are. */
    val notes: Int get() = count(NOTES) - lists
    val lists: Int get() = tables[NOTES].orEmpty().count { (it["checklist"] as? JsonPrimitive)?.intOrNull == 1 }
    val reminders: Int get() = count("reminders")
    val events: Int get() = count("events")
    val automations: Int get() = count("automations")

    private fun count(table: String): Int = tables[table].orEmpty().size

    /** The file. */
    fun text(): String = JSON.encodeToString(JsonObject.serializer(), content)

    companion object {
        const val FORMAT = "ozer-backup/1"
        internal const val FORMAT_KEY = "format"
        internal const val APP = "app"
        internal const val MADE = "made"
        internal const val DATABASE = "database"
        internal const val TABLES = "tables"
        internal const val SETTINGS = "settings"
        internal const val NFC_TAGS = "nfc_tags"

        internal const val NOTES = "notes"

        private val JSON = Json { prettyPrint = true }

        /** More than any backup is, and what the memory of a phone still has room for. */
        private const val MOST_BYTES = 32 * 1024 * 1024

        /** What a file says, or null when it is too long to be a backup: a film can be picked too, by mistake. */
        fun textOf(file: InputStream, most: Int = MOST_BYTES): String? {
            val read = ByteArrayOutputStream()
            val part = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val length = file.read(part)
                if (length < 0) return read.toByteArray().decodeToString()
                if (read.size() + length > most) return null
                read.write(part, 0, length)
            }
        }

        /** Reads a file. */
        fun read(text: String): Read {
            val content = runCatching { JSON.parseToJsonElement(text) as? JsonObject }.getOrNull()
            val format = content?.get(FORMAT_KEY).text()
            if (content == null || format?.startsWith("ozer-backup/") != true) return Read.NotABackup
            val backup = Backup(content)
            val newer = format != FORMAT || backup.database > OzerDatabase.VERSION
            return if (newer) Read.Newer else Read.Ok(backup)
        }

        private fun Any?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
    }

    sealed interface Read {
        data class Ok(val backup: Backup) : Read

        /** Some other file. */
        data object NotABackup : Read

        /** Made by a later version of the app, which keeps what this one does not know. */
        data object Newer : Read
    }
}
