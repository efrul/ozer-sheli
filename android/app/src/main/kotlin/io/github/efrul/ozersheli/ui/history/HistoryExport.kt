package io.github.efrul.ozersheli.ui.history

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.HistoryEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * "ייצוא היומן" (docs/design/screens.md §13): every request in history, with how it was understood, which tool answered
 * and what the assistant said, as an `ozer-log/1` JSON file (`schemas/ozer-log.schema.json`). The file is written to
 * the app's cache only when the user exports, and leaves the phone only through the share sheet they choose from.
 */
object HistoryExport {
    const val FORMAT = "ozer-log/1"
    private const val DIR = "exports"

    /** The file's text: a header, then one object per entry, oldest first. */
    fun json(entries: List<HistoryEntry>, appVersion: String, exported: Instant, zone: ZoneId): String {
        val list = JSONArray()
        for (entry in entries) {
            list.put(
                JSONObject()
                    .put(
                        "time",
                        DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                            Instant.ofEpochMilli(entry.createdAt).atZone(zone),
                        ),
                    )
                    .put("text", entry.text)
                    .put("source", entry.source)
                    .put("understood", entry.understood ?: JSONObject.NULL)
                    .put("tool", entry.toolId ?: JSONObject.NULL)
                    .put("score", entry.score?.let { (it * 1000).roundToInt() / 1000.0 } ?: JSONObject.NULL)
                    .put("outcome", entry.outcome)
                    .put("said", entry.say ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("app", appVersion)
            .put("exported", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(exported.atZone(zone)))
            .put("count", entries.size)
            .put("entries", list)
            .toString(2)
    }

    /** Writes [text] to the cache as `ozer-log-<date>.json`, replacing an earlier export of the same day. */
    fun write(context: Context, text: String, date: LocalDate): File {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        // Only the latest export is kept: the files are for sharing, not an archive.
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, "ozer-log-$date.json").apply { writeText(text) }
    }

    /** The share sheet for [file], through the app's file provider; nothing is sent until a target is chosen. */
    fun share(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(
                Intent.EXTRA_SUBJECT,
                context.getString(R.string.history_export_subject, file.nameWithoutExtension),
            )
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, context.getString(R.string.history_export))
    }
}
