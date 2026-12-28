package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.AppAnswer
import io.github.efrul.ozersheli.platform.AppQueries
import org.json.JSONArray
import org.json.JSONObject

/**
 * `app.query`: asks an app that implements the inter-app query contract (`ozer-app-query/1`,
 * docs/skills-system/app-query.md) and returns its answer's `data` as fields, so `say` can use `{result.<field>}`.
 * `app` is the package and `type` the query's type; every other argument goes into the query as it is. To read a short
 * list aloud: `list` names a field of the answer that holds a list, `line` is a line per item with its fields in
 * `{{field}}` ("{{name}}, {{distance_m}} מ׳"), `title` comes first, and `limit` (5) caps the lines; the lines are in
 * `text`, and `count` is the list's length. A failure is `app.query: <error>`, with the app's error code.
 */
class AppQuery(private val apps: AppQueries) : Builtin {
    override val id = "app.query"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val app = Args.string(args, "app") ?: return BuiltinResult.fail("missing app")
        val type = Args.string(args, "type") ?: return BuiltinResult.fail("missing type")
        val query = JSONObject().put("type", type)
        for ((key, value) in args) {
            if (key !in OWN && value != null && value != "") query.put(key, Json.from(value))
        }
        val data = when (val answer = apps.query(app, query)) {
            is AppAnswer.Failed -> return BuiltinResult.fail("app.query: ${answer.error}")
            is AppAnswer.Ok -> Json.toMap(answer.data)
        }
        val list = Args.string(args, "list")?.let { data[it] as? List<*> }
        val text = list?.let {
            RowText.render(
                rows = it,
                line = Args.string(args, "line"),
                title = Args.string(args, "title"),
                limit = (Args.int(args, "limit") ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT),
            )
        }
        return BuiltinResult(
            data = data + buildMap {
                put("app", app)
                put("type", type)
                if (list != null) put("count", list.size)
                if (text != null) put("text", text)
            },
        )
    }

    private companion object {
        /** Arguments of the builtin itself, not of the query. */
        val OWN = setOf("app", "type", "list", "line", "title", "limit")
        const val DEFAULT_LIMIT = 5
        const val MAX_LIMIT = 20
    }
}

/** Plain Kotlin values ↔ org.json, for queries and answers. */
internal object Json {
    /** A builtin argument as a JSON value: maps and lists become objects and arrays. */
    fun from(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply { value.forEach { (k, v) -> put(k.toString(), from(v)) } }
        is List<*> -> JSONArray().apply { value.forEach { put(from(it)) } }
        is Boolean, is Int, is Long, is Double, is String -> value
        is Number -> value.toDouble()
        else -> value.toString()
    }

    fun toMap(json: JSONObject): Map<String, Any?> = json.keys().asSequence().associateWith { toValue(json.opt(it)) }

    private fun toValue(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> toMap(value)
        is JSONArray -> (0 until value.length()).map { toValue(value.opt(it)) }
        is Int -> value.toLong()
        else -> value
    }
}

/** A short list as lines of text: "{{name}}, {{distance_m}} מ׳" per item. */
internal object RowText {
    // The last brace is escaped for Android, whose regular expressions refuse one that is not.
    private val FIELD = Regex("""\{([A-Za-z_][A-Za-z0-9_.]*)\}""")

    fun render(rows: List<*>, line: String?, title: String?, limit: Int): String {
        val lines = rows.take(limit).map { row ->
            when {
                line == null -> row.toString()
                row is Map<*, *> -> FIELD.replace(line) { match -> field(row, match.groupValues[1]) }
                else -> FIELD.replace(line) { row.toString() }
            }
        }
        return (listOfNotNull(title) + lines).joinToString("\n")
    }

    /** "a.b" reaches into nested maps; a missing field is empty, a list is joined with commas. */
    private fun field(row: Map<*, *>, path: String): String {
        var value: Any? = row
        for (part in path.split('.')) value = (value as? Map<*, *>)?.get(part)
        return when (value) {
            null -> ""
            is List<*> -> value.joinToString(", ")
            is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
            else -> value.toString()
        }
    }
}
