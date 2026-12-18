package io.github.efrul.ozersheli.executors

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/** What [ContentRows] is asked: a provider's URI and the usual query arguments. */
data class RowsRequest(
    val uri: String,
    val projection: List<String>? = null,
    val selection: String? = null,
    val args: List<String>? = null,
    val sort: String? = null,
)

/** The rows a provider gave, or why there are none. */
sealed interface RowsRead {
    data class Ok(val rows: List<Map<String, Any?>>) : RowsRead

    /** `not_found` (no such provider, or it gave nothing), `denied` (it needs a permission), `bad_request`. */
    data class Failed(val error: String) : RowsRead
}

/** Reads rows from a content provider: the phone's, or a fake in tests. */
fun interface ContentRows {
    fun read(request: RowsRequest, max: Int): RowsRead
}

/** [ContentRows] through the [ContentResolver]: text, whole and decimal numbers; binary columns are left out. */
class ResolverRows(private val resolver: ContentResolver) : ContentRows {
    override fun read(request: RowsRequest, max: Int): RowsRead {
        val cursor = try {
            resolver.query(
                Uri.parse(request.uri),
                request.projection?.toTypedArray(),
                request.selection,
                request.args?.toTypedArray(),
                request.sort,
            )
        } catch (_: SecurityException) {
            return RowsRead.Failed(DENIED)
        } catch (_: IllegalArgumentException) {
            return RowsRead.Failed(BAD_REQUEST)
        } catch (_: UnsupportedOperationException) {
            return RowsRead.Failed(BAD_REQUEST)
        } ?: return RowsRead.Failed(NOT_FOUND)
        return cursor.use { RowsRead.Ok(rows(it, max)) }
    }

    private fun rows(cursor: Cursor, max: Int): List<Map<String, Any?>> {
        val rows = ArrayList<Map<String, Any?>>()
        while (rows.size < max && cursor.moveToNext()) {
            rows += (0 until cursor.columnCount).mapNotNull { i ->
                when (cursor.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> cursor.getColumnName(i) to null
                    Cursor.FIELD_TYPE_INTEGER -> cursor.getColumnName(i) to cursor.getLong(i)
                    Cursor.FIELD_TYPE_FLOAT -> cursor.getColumnName(i) to cursor.getDouble(i)
                    Cursor.FIELD_TYPE_STRING -> cursor.getColumnName(i) to cursor.getString(i)
                    else -> null
                }
            }.toMap()
        }
        return rows
    }

    companion object {
        const val NOT_FOUND = "not_found"
        const val DENIED = "denied"
        const val BAD_REQUEST = "bad_request"
    }
}

/**
 * `content.query`: rows from another app's content provider (docs/skills-system/builtins.md). `uri` is required;
 * `projection`, `selection`, `args` and `sort` go to the provider as they are. `where` keeps the rows whose columns
 * equal its values, read on the assistant's side, since some providers ignore a selection. `limit` (5, at most 50) caps
 * the rows; `require: true` makes no row a failure, so the tool says its `he.fail`. Returns `count`, `rows`, `first`
 * (so `say` can use `{result.first.steps}`) and `authority`; with `line`, also `text`: `title` and a line per row,
 * the row's columns in `{{column}}`. A failure is `content.query: <error>` ([ResolverRows]).
 */
class ContentQuery(private val provider: ContentRows) : Builtin {
    override val id = "content.query"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val uri = Args.string(args, "uri") ?: return BuiltinResult.fail("missing uri")
        val authority = authority(uri) ?: return BuiltinResult.fail("content.query: ${ResolverRows.BAD_REQUEST}")
        val limit = (Args.int(args, "limit") ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val where = (args["where"] as? Map<*, *>).orEmpty()
            .mapNotNull { (key, value) -> value?.let { key.toString() to CellText.of(it) } }
        val request = RowsRequest(
            uri = uri,
            projection = list(args["projection"]),
            selection = Args.string(args, "selection"),
            args = list(args["args"]),
            sort = Args.string(args, "sort"),
        )
        val read = provider.read(request, max = if (where.isEmpty()) limit else SCAN_LIMIT)
        val rows = when (read) {
            is RowsRead.Failed -> return BuiltinResult.fail("content.query: ${read.error}")
            is RowsRead.Ok -> read.rows
        }
        val matching = rows.filter { row -> where.all { (column, value) -> CellText.of(row[column]) == value } }
            .take(limit)
        if (matching.isEmpty() && Args.bool(args, "require") == true) {
            return BuiltinResult.fail("content.query: ${ResolverRows.NOT_FOUND}")
        }
        val line = Args.string(args, "line")
        return BuiltinResult(
            data = buildMap {
                put("authority", authority)
                put("count", matching.size)
                put("rows", matching)
                matching.firstOrNull()?.let { put("first", it) }
                if (line != null) put("text", RowText.render(matching, line, Args.string(args, "title"), limit))
            },
        )
    }

    private fun list(value: Any?): List<String>? = when (value) {
        null -> null
        is List<*> -> value.mapNotNull { it?.let(CellText::of) }.takeIf { it.isNotEmpty() }
        else -> CellText.of(value).split(',').map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val DEFAULT_LIMIT = 5
        private const val MAX_LIMIT = 50

        /** Rows read to filter with `where`: enough for a daily table of a few years. */
        private const val SCAN_LIMIT = 2000

        /** `content://<authority>/…` → the authority, or null for anything else. */
        fun authority(uri: String): String? = uri.removePrefix("content://")
            .takeIf { it != uri }
            ?.substringBefore('/')
            ?.substringBefore('?')
            ?.takeIf { it.isNotBlank() }
    }
}

/** A cell as text, as `where` compares it: whole numbers without ".0". */
private object CellText {
    fun of(value: Any?): String = when (value) {
        null -> ""
        is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
        is Float -> of(value.toDouble())
        else -> value.toString()
    }
}
