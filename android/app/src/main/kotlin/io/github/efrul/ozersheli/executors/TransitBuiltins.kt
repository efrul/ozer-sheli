package io.github.efrul.ozersheli.executors

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.TransitAnswer
import io.github.efrul.ozersheli.platform.TransitApi
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * `transit.departures`: the next departures at a stop, from Moovidos, by the timetable (Moovidos has no real-time
 * data). `stop` is the code on the stop's sign, or a name to search for; `line` keeps one line, or several ("71 ו-74").
 * [asked] is told the names of the stop that was found, as it was said and as Moovidos calls it.
 */
class TransitDepartures(private val api: TransitApi, private val asked: suspend (names: List<String>) -> Unit = {}) :
    Builtin {
    override val id = "transit.departures"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val stop = Args.string(args, "stop") ?: return BuiltinResult.fail("missing stop")
        val lines = Transit.lines(Args.string(args, "line"))
        val found = Transit.stop(api, stop, lines.firstOrNull())
            ?: return BuiltinResult.fail(Transit.failure("not_found"))
        val query = JSONObject().put("type", "stop").put("code", found.code)
            .put("departures", if (lines.size == 1) NEXT_OF_ONE else NEXT_OF_ALL)
        val data = when (val answer = api.query(query)) {
            is TransitAnswer.Failed -> return BuiltinResult.fail(Transit.failure(answer.error))
            is TransitAnswer.Ok -> answer.data
        }
        if (!context.dryRun) asked(listOfNotNull(found.said, data.optString("name").takeIf { it.isNotBlank() }))
        return BuiltinResult(data = TransitText.departures(data, context.now, lines))
    }

    private companion object {
        /** How many departures of each line are asked for: of all the lines at the stop, and of the one that is asked about. */
        const val NEXT_OF_ALL = 2
        const val NEXT_OF_ONE = 5
    }
}

/**
 * `transit.nearby`: the stops nearest a point (`lat`, `lon`, from `location.here`) or a place Moovidos knows by name
 * (`place`), with their lines and how far they are as the crow flies. `line` keeps the stops it goes through, among the
 * [AROUND] nearest ones.
 */
class TransitNearby(private val api: TransitApi) : Builtin {
    override val id = "transit.nearby"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val limit = (Args.int(args, "limit") ?: 3).coerceIn(1, AROUND)
        val line = Args.string(args, "line")?.filterNot(Char::isWhitespace)
        val point = Transit.point(api, args) ?: return BuiltinResult.fail(Transit.failure("not_found"))
        val query = JSONObject().put("type", "nearby").put("lat", point.first).put("lon", point.second)
            .put("limit", if (line == null) limit else AROUND)
        val data = when (val answer = api.query(query)) {
            is TransitAnswer.Failed -> return BuiltinResult.fail(Transit.failure(answer.error))
            is TransitAnswer.Ok -> answer.data
        }
        val stops = TransitText.stopsOf(data, line)
        if (stops.isEmpty()) return BuiltinResult.fail(Transit.failure(if (line == null) "not_found" else "no_line"))
        return BuiltinResult(data = TransitText.nearby(stops.take(limit), line))
    }

    private companion object {
        /** The most stops asked for at once. */
        const val AROUND = 10
    }
}

/**
 * `transit.route`: the recommended trip by bus or train, from Moovidos. `to` is a place by name; the start is `from`
 * by name, or the point `lat`, `lon` (the phone's position, from `location.here`). `time` with `arrive_by` asks to
 * arrive by then; `date` is another day. The user's settings in Moovidos (walking, transfers, trains) apply.
 */
class TransitRoute(private val api: TransitApi) : Builtin {
    override val id = "transit.route"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val to = Args.string(args, "to") ?: return BuiltinResult.fail("missing to")
        val lat = Args.double(args, "lat")
        val lon = Args.double(args, "lon")
        val from: Any = Args.string(args, "from")?.let { JSONObject().put("text", it) }
            ?: if (lat != null && lon != null) {
                JSONObject().put("lat", lat).put("lon", lon).put("name", "המיקום הנוכחי")
            } else {
                return BuiltinResult.fail("missing from")
            }
        val query = JSONObject().put("type", "route").put("from", from).put("to", JSONObject().put("text", to))
            .put("limit", 3)
        Args.string(args, "time")?.let { Transit.time(it) }?.let { query.put("time", it) }
        Args.string(args, "date")?.let { Transit.date(it) }?.let { query.put("date", it) }
        if (Args.bool(args, "arrive_by") == true) query.put("arrive_by", true)
        val data = when (val answer = api.query(query)) {
            is TransitAnswer.Failed -> return BuiltinResult.fail(Transit.failure(answer.error))
            is TransitAnswer.Ok -> answer.data
        }
        val result = TransitText.route(data, context.now.toLocalDate())
            ?: return BuiltinResult.fail(Transit.failure("no_route"))
        return BuiltinResult(data = result)
    }
}

/** `transit.line`: a line's directions, from Moovidos; every line by that number when several companies run one. */
class TransitLine(private val api: TransitApi) : Builtin {
    override val id = "transit.line"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val line = Args.string(args, "line")?.filterNot(Char::isWhitespace) ?: return BuiltinResult.fail("missing line")
        val data = when (val answer = api.query(JSONObject().put("type", "line").put("line", line))) {
            is TransitAnswer.Failed -> return BuiltinResult.fail(Transit.failure(answer.error))
            is TransitAnswer.Ok -> answer.data
        }
        val result = TransitText.line(data, line) ?: return BuiltinResult.fail(Transit.failure("not_found"))
        return BuiltinResult(data = result)
    }
}

/**
 * `transit.dial`: the number Moovidos would call for a stop: the lines' call center, with the stop's code and the
 * lines already keyed in (pauses and menu keys included). `line` is one line, several ("71 ו-74", sent as "71*74"), or
 * none for all the lines at the stop. Calls right away (`ACTION_CALL`) with `direct: true`, or without `direct` when
 * "חיוג ישיר" is on ([directCalls]), and without `CALL_PHONE` then fails with `permission
 * android.permission.CALL_PHONE`, so the card asks for it; else opens the dialer on it. A train station has none.
 */
class TransitDial(
    private val context: Context,
    private val api: TransitApi,
    private val screens: Screens = Screens(context),
    private val directCalls: suspend () -> Boolean = { false },
) : Builtin {
    override val id = "transit.dial"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val stop = Args.string(args, "stop") ?: return BuiltinResult.fail("missing stop")
        val lines = Transit.lines(Args.string(args, "line"))
        val direct = CallMode.direct(args, directCalls)
        if (direct && !CallMode.allowed(this.context)) {
            return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.CALL_PHONE))
        }
        val code = Transit.stop(api, stop, lines.firstOrNull())?.code
            ?: return BuiltinResult.fail(Transit.failure("not_found"))
        val query = JSONObject().put("type", "dial").put("code", code)
        if (lines.isNotEmpty()) query.put("line", lines.joinToString("*"))
        val data = when (val answer = api.query(query)) {
            is TransitAnswer.Failed -> return BuiltinResult.fail(Transit.failure(answer.error))
            is TransitAnswer.Ok -> answer.data
        }
        val uri = data.optString("uri").takeIf { it.isNotBlank() && it != "null" }
            ?: return BuiltinResult.fail(Transit.failure("no_dial"))
        val result = mapOf(
            "code" to code,
            "name" to data.optString("name"),
            "number" to data.optString("number"),
            "lines" to Transit.spoken(lines),
            "direct" to direct,
            "action" to CallMode.action(direct),
        )
        if (context.dryRun) return BuiltinResult(data = result)
        val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse(uri))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(this.context.packageManager) == null) return BuiltinResult.fail("no dialer")
        return try {
            screens.open(intent, "חיוג לקו המידע של התחנה", result)
        } catch (_: SecurityException) {
            BuiltinResult.fail(MissingAccess.reason(Manifest.permission.CALL_PHONE))
        }
    }
}

/** Shared lookups of the transit builtins. */
internal object Transit {
    /** The failure reason of a builtin: "moovidos: <error>", for logs; the tool's `he.fail` is what is said. */
    fun failure(error: String) = "moovidos: $error"

    /** A stop's [code], and the name it was found by; null when the code itself was said. */
    class Stop(val code: String, val said: String? = null)

    /**
     * The stop [stop]: by its code when it is one, else the first stop Moovidos finds by that name (and [line]). A name
     * that was not known may still have the letter that came before it in the request ("בשער יפו"): nothing is found by
     * it, and then it is looked for without the letter.
     */
    suspend fun stop(api: TransitApi, stop: String, line: String?): Stop? {
        val digits = stop.filterNot(Char::isWhitespace)
        if (digits.isNotEmpty() && digits.all(Char::isDigit)) return Stop(digits)
        val names = listOfNotNull(stop, stop.drop(1).takeIf { stop.first() in "במל" && it.length >= MIN_NAME })
        return names.firstNotNullOfOrNull { name -> search(api, name, line)?.let { Stop(it, said = name) } }
    }

    private const val MIN_NAME = 3

    private suspend fun search(api: TransitApi, stop: String, line: String?): String? {
        val q = listOfNotNull(line, stop).joinToString(" ")
        val answer = api.query(JSONObject().put("type", "search").put("q", q).put("tab", "lines").put("limit", 5))
        val stops = (answer as? TransitAnswer.Ok)?.data?.optJSONArray("stops") ?: return null
        return stops.optJSONObject(0)?.optString("code")?.takeIf { it.isNotBlank() }
    }

    /** The request that calls the lines' centre of the stop [code], for [line] or for all of them. */
    fun callFor(code: String, line: String? = null): String =
        "להתקשר למוקד הקווים של " + if (line == null) "תחנה $code" else "קו $line בתחנה $code"

    /** The line numbers in [text] ("71", "71 ו-74", "קווים 4א ו-18"); empty for none, which means all the lines. */
    fun lines(text: String?): List<String> =
        Regex("""\d+[א-ת]?""").findAll(text.orEmpty()).map { it.value }.distinct().toList()

    /** "קו 71", "קווים 71 ו-74", or "כל הקווים". */
    fun spoken(lines: List<String>): String = when (lines.size) {
        0 -> "כל הקווים"
        1 -> "קו ${lines[0]}"
        else -> "קווים " + lines.dropLast(1).joinToString(", ") + " ו-" + lines.last()
    }

    /** The point of `lat`, `lon`, or of the place `place` as Moovidos resolves it. */
    suspend fun point(api: TransitApi, args: Map<String, Any?>): Pair<Double, Double>? {
        val lat = Args.double(args, "lat")
        val lon = Args.double(args, "lon")
        if (lat != null && lon != null) return lat to lon
        val place = Args.string(args, "place") ?: return null
        val answer = api.query(JSONObject().put("type", "resolve").put("q", place))
        val first = (answer as? TransitAnswer.Ok)?.data?.optJSONArray("places")?.optJSONObject(0) ?: return null
        if (!first.has("lat") || !first.has("lon")) return null
        return first.getDouble("lat") to first.getDouble("lon")
    }

    /** "HH:MM" from a time value ("08:30", "2026-12-18T08:30"). */
    fun time(value: String): String? = Regex("""(\d{1,2}):(\d{2})""").find(value)?.let { m ->
        "%02d:%s".format(Locale.ROOT, m.groupValues[1].toInt(), m.groupValues[2])
    }

    /** "yyyyMMdd" from a date value ("2026-12-18", "2026-12-18T08:30"). */
    fun date(value: String): String? =
        Regex("""(\d{4})-(\d{2})-(\d{2})""").find(value)?.let { m -> m.groupValues.drop(1).joinToString("") }
}

/** Moovidos's answers in words. */
internal object TransitText {
    private const val MAX_ROWS = 6
    private const val MAX_ITEMS = 20
    private const val SOON_MINUTES = 60

    private data class Departure(val time: String, val inMinutes: Int)

    private data class Row(
        val line: String,
        val headsign: String,
        val first: Departure,
        val next: Departure?,
        val all: List<Departure> = listOfNotNull(first, next),
    )

    /** A stop's departures, of the lines [of] or of all: a line for each line and direction, the soonest first. */
    fun departures(data: JSONObject, now: LocalDateTime, of: List<String>): Map<String, Any?> {
        val name = data.optString("name").ifBlank { data.optString("code") }
        val rows = mutableListOf<Row>()
        val lines = data.optJSONArray("lines") ?: JSONArray()
        for (i in 0 until lines.length()) {
            val entry = lines.optJSONObject(i) ?: continue
            val number = entry.optString("line")
            if (of.isNotEmpty() && number !in of) continue
            val directions = entry.optJSONArray("directions") ?: continue
            for (j in 0 until directions.length()) {
                val direction = directions.optJSONObject(j) ?: continue
                val times = (direction.optJSONArray("departures") ?: JSONArray()).let { list ->
                    (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                        .map { Departure(it.optString("time"), it.optInt("in_minutes")) }
                        .let(::inOrder)
                }
                if (times.isEmpty()) continue
                rows += Row(number, direction.optString("headsign"), times[0], times.getOrNull(1), times)
            }
        }
        rows.sortBy { it.first.inMinutes }
        val minutesLeft = ChronoUnit.MINUTES.between(now.toLocalTime(), LocalTime.MAX).toInt()
        val text = if (rows.isEmpty()) {
            if (of.isNotEmpty()) {
                "בתחנה $name אין יציאות קרובות של ${Transit.spoken(
                    of,
                )}."
            } else {
                "בתחנה $name אין יציאות קרובות."
            }
        } else {
            "בתחנה $name:\n" + rows.take(MAX_ROWS).joinToString("\n") { row ->
                // "מחר" once: after a last bus today at 14:33, "ב-12:43" alone would be earlier than it.
                val then = row.next?.let { next ->
                    val nextDay = row.first.inMinutes <= minutesLeft && next.inMinutes > minutesLeft
                    val tomorrow = if (nextDay) "מחר " else ""
                    ", ואחריו ${tomorrow}ב-${next.time}"
                }.orEmpty()
                "קו ${row.line} ${hebrewPrefix("ל", row.headsign)}: ${whenLeaves(row.first, minutesLeft)}$then"
            }
        }
        val code = data.optString("code")
        val dial = data.optJSONObject("dial")?.optString("uri")
        return mapOf(
            "code" to code,
            "name" to name,
            "address" to data.optString("address"),
            "lat" to data.optDouble("lat").takeUnless { it.isNaN() },
            "lon" to data.optDouble("lon").takeUnless { it.isNaN() },
            "dial" to dial,
            // To call the lines' centre for all of the stop; a train station has none.
            "call" to code.takeIf { dial != null }?.let { Transit.callFor(it) },
            "count" to rows.size,
            "next" to rows.firstOrNull()?.first?.time,
            // A row for each line and direction (docs/design/screens.md §18): Moovidos has the timetable only.
            "items" to rows.take(MAX_ITEMS).map { row ->
                mapOf(
                    "line" to row.line,
                    "headsign" to row.headsign,
                    "to" to hebrewPrefix("ל", row.headsign),
                    "eta" to eta(row.first, minutesLeft),
                    "detail" to listOfNotNull("לפי הלוח", later(row.all, minutesLeft)).joinToString(" · "),
                    // What is asked by a tap, when it is one of several, and by its call button.
                    "request" to "קו ${row.line} תחנה $code".takeIf { of.size != 1 },
                    "call" to code.takeIf { dial != null }?.let { Transit.callFor(it, row.line) },
                )
            },
            // A row for each departure, the soonest first: the "זמנים" of a stop (screens.md §18, transit-stop). The
            // card groups them by line and direction for its "קווים".
            "departures" to rows.flatMap { row -> row.all.take(DEPARTURES_PER_DIRECTION).map { row to it } }
                .sortedBy { (_, departure) -> departure.inMinutes }
                .take(MAX_ITEMS)
                .map { (row, departure) ->
                    mapOf(
                        "line" to row.line,
                        "headsign" to row.headsign,
                        "to" to hebrewPrefix("ל", row.headsign),
                        "eta" to eta(departure, minutesLeft),
                        "time" to departure.time,
                        "detail" to "לפי הלוח",
                    )
                },
            "text" to text,
        )
    }

    /** They come one after the other, so one that is said to be sooner than the one before it is the day after. */
    private fun inOrder(departures: List<Departure>): List<Departure> = departures.fold(emptyList()) { before, next ->
        val last = before.lastOrNull()?.inMinutes ?: 0
        val days = if (next.inMinutes >= last || before.isEmpty()) 0 else (last - next.inMinutes + DAY - 1) / DAY
        before + next.copy(inMinutes = next.inMinutes + days * DAY)
    }

    /** "ואז 08:19", or for one line "ואז 08:19, 08:34, 08:49"; and "ואז מחר 05:42" after the last one today. */
    private fun later(departures: List<Departure>, minutesLeft: Int): String? {
        val tomorrow = departures.firstOrNull { it.inMinutes > minutesLeft }?.takeIf { it !== departures.first() }
        return departures.drop(1).takeIf { it.isNotEmpty() }
            ?.joinToString(", ", prefix = "ואז ") { if (it === tomorrow) "מחר ${it.time}" else it.time }
    }

    private const val DEPARTURES_PER_DIRECTION = 3

    private const val DAY = 24 * 60

    /** At a row's end: "עכשיו", "4 דק׳", "09:52", "מחר 05:42". */
    private fun eta(departure: Departure, minutesLeft: Int): String = when {
        departure.inMinutes <= 0 -> "עכשיו"
        departure.inMinutes < SOON_MINUTES -> "${departure.inMinutes} דק׳"
        departure.inMinutes > minutesLeft -> "מחר ${departure.time}"
        else -> departure.time
    }

    private fun whenLeaves(departure: Departure, minutesLeft: Int): String = when {
        departure.inMinutes <= 0 -> "עכשיו (${departure.time})"
        departure.inMinutes == 1 -> "בעוד דקה (${departure.time})"
        departure.inMinutes < SOON_MINUTES -> "בעוד ${departure.inMinutes} דקות (${departure.time})"
        departure.inMinutes > minutesLeft -> "מחר ב-${departure.time}"
        else -> "ב-${departure.time}"
    }

    /** The stops of a `nearby` answer, the nearest first; with [line], only those it goes through. */
    fun stopsOf(data: JSONObject, line: String?): List<JSONObject> {
        val stops = objects(data.optJSONArray("stops"))
        if (line == null) return stops
        return stops.filter { stop ->
            val lines = stop.optJSONArray("lines")
            (0 until (lines?.length() ?: 0)).any { lines!!.optString(it) == line }
        }
    }

    /** The nearest stops, at least one, of [line] or of any: a title, then a line per stop with its distance and lines. */
    fun nearby(list: List<JSONObject>, line: String? = null): Map<String, Any?> {
        val first = list.first()
        val head = if (line == null) "התחנות הקרובות" else "התחנות הקרובות של קו $line"
        val text = "$head:\n" + list.joinToString("\n") { stop ->
            // Of one line its stops are asked for, and not what else comes there.
            val lines = if (line == null) lines(stop.optJSONArray("lines")) else ""
            "${stop.optString("name")}, ${distance(stop.optInt("distance_m"))}" +
                (if (lines.isEmpty()) "" else ": $lines")
        }
        return mapOf(
            "code" to first.optString("code"),
            "name" to first.optString("name"),
            "address" to first.optString("address"),
            "distance" to first.optInt("distance_m"),
            "count" to list.size,
            "items" to list.map { stop ->
                val code = stop.optString("code")
                val lines = lines(stop.optJSONArray("lines"))
                mapOf(
                    "code" to code,
                    "name" to stop.optString("name"),
                    "detail" to listOf(distance(stop.optInt("distance_m")), lines).filter { it.isNotBlank() }
                        .joinToString(" · "),
                    "request" to if (line == null) "תחנה $code" else "קו $line תחנה $code",
                    "call" to code.takeIf { it.isNotBlank() }?.let { Transit.callFor(it, line) },
                )
            },
            "text" to text,
        )
    }

    /** "התחנה הקרובה: סילבר (יפו 97), 120 מ׳." for "איפה אני". */
    fun nearest(stop: JSONObject): String {
        val name = stop.optString("name")
        val address = stop.optString("address").takeIf { it.isNotBlank() && it != "…" && it !in name }
        val where = address?.let { "$name ($it)" } ?: name
        return "התחנה הקרובה: $where, ${distance(stop.optInt("distance_m"))}."
    }

    /** "120 מ׳", "1.4 ק״מ". */
    fun distance(meters: Int): String = if (meters < 1000) {
        "${(meters / 10.0).roundToInt() * 10} מ׳"
    } else {
        "%.1f ק״מ".format(Locale.ROOT, meters / 1000.0)
    }

    /** "קו 5", "קווים 1, 3 ו-5", "קווים 1, 3, 5, 7, 9 ועוד 4". */
    private fun lines(array: JSONArray?): String {
        val all = (0 until (array?.length() ?: 0)).map { array!!.optString(it) }.filter { it.isNotBlank() }
        return when {
            all.isEmpty() -> ""
            all.size == 1 -> "קו ${all[0]}"
            all.size <= 5 -> "קווים " + all.dropLast(1).joinToString(", ") + " ו-" + all.last()
            else -> "קווים " + all.take(5).joinToString(", ") + " ועוד ${all.size - 5}"
        }
    }

    /** The recommended trip: a title, a line per ride, and when it arrives; null when there is no trip. */
    fun route(data: JSONObject, today: LocalDate): Map<String, Any?>? {
        val journeys = data.optJSONArray("journeys") ?: return null
        val journey = journeys.optJSONObject(0) ?: return null
        val legs = journey.optJSONArray("legs") ?: JSONArray()
        val rides = (0 until legs.length()).mapNotNull { legs.optJSONObject(it) }
            .filter { it.optString("type") == "ride" }
        val minutes = journey.optInt("duration_minutes")
        val took = HebrewText.duration(minutes * 60L)
        val serviceDay = data.optString("date").takeIf { it.length == 8 }
            ?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
        val day = serviceDay?.let { departureDay(it, journey.optString("departure"), today) }
            ?.takeIf { it != today }
            ?.let { " ${HebrewText.relativeDay(it, today)}" }
            .orEmpty()
        val text = if (rides.isEmpty()) {
            "אפשר ללכת ברגל$day: $took."
        } else {
            val steps = rides.mapIndexed { i, leg ->
                val from = leg.optJSONObject("from")?.optString("name").orEmpty()
                val ride = "קו ${leg.optString("line")} ${hebrewPrefix("מ", from)} ב-${leg.optString("departure")}"
                if (i == 0) ride else "ואז $ride"
            }
            val transfers = when (val n = journey.optInt("transfers")) {
                0 -> "בלי החלפות"
                1 -> "עם החלפה אחת"
                else -> "עם $n החלפות"
            }
            val walk = journey.optInt("walk_minutes").takeIf { it > 0 }?.let { ", ו-$it דקות הליכה" }.orEmpty()
            "הדרך המומלצת$day:\n" + steps.joinToString("\n") +
                "\nמגיעים ב-${journey.optString("arrival")}, אחרי $took, $transfers$walk."
        }
        return mapOf(
            // A row for each ride: its line, where to get on, and when.
            "items" to rides.map { leg ->
                mapOf(
                    "line" to leg.optString("line"),
                    "from" to leg.optJSONObject("from")?.optString("name").orEmpty(),
                    "departure" to leg.optString("departure"),
                )
            },
            "steps" to steps(journey, legs, data.optJSONObject("to")?.optString("name")),
            // Every way Moovidos found, the recommended one first, for the sheet (screens.md §18).
            "trips" to objects(journeys).map { trip(it, day.trim().ifEmpty { null }) },
            "departure" to journey.optString("departure"),
            "arrival" to journey.optString("arrival"),
            "minutes" to minutes,
            "transfers" to journey.optInt("transfers"),
            "from" to data.optJSONObject("from")?.optString("name"),
            "to" to data.optJSONObject("to")?.optString("name"),
            "text" to text,
        )
    }

    /**
     * The trip on a time line (screens.md §18, transit-trip): a step for each walk and ride, and the arrival. A ride has
     * its line, where to get on and when; a walk has the time it starts when Moovidos gives it, or when the trip leaves
     * if it is the first step. What Moovidos leaves out of a leg is left out of its step.
     */
    private fun steps(journey: JSONObject, legs: JSONArray, to: String?): List<Map<String, Any?>> {
        val list = (0 until legs.length()).mapNotNull { legs.optJSONObject(it) }
        val steps = list.mapIndexed { i, leg ->
            val time = leg.optString("departure").ifBlank { if (i == 0) journey.optString("departure") else "" }
            if (leg.optString("type") == "ride") {
                val from = leg.optJSONObject("from")?.optString("name").orEmpty()
                val until = leg.optJSONObject("to")?.optString("name").orEmpty()
                val line = leg.optString("line")
                val title = listOfNotNull(
                    "קו $line",
                    hebrewPrefix("מ", from).takeIf { from.isNotBlank() },
                    until.takeIf { it.isNotBlank() }?.let { "עד $it" },
                ).joinToString(" ")
                mapOf("kind" to "ride", "line" to line, "time" to time, "title" to title)
            } else {
                val next = list.getOrNull(i + 1)?.optJSONObject("from")?.optString("name").orEmpty()
                val minutes = leg.optInt("minutes").takeIf { it > 0 }?.let { " $it דק׳" }.orEmpty()
                mapOf(
                    "kind" to "walk",
                    "time" to time,
                    "title" to ("הליכה" + minutes + if (next.isNotBlank()) " ${hebrewPrefix("ל", next)}" else ""),
                )
            }
        }
        val arrive = mapOf("kind" to "arrive", "time" to journey.optString("arrival"), "title" to (to ?: "הגעה"))
        return steps + arrive
    }

    /**
     * One way to go, as the sheet draws it: when it leaves and arrives, its [day] when that is not today, and its walks
     * and rides. The walk before the first ride and after the last one is worked out from the times when Moovidos does
     * not say it; what is not known is left out.
     */
    private fun trip(journey: JSONObject, day: String?): Map<String, Any?> {
        val legs = objects(journey.optJSONArray("legs"))
        val isRide = { leg: JSONObject -> leg.optString("type") == "ride" }
        val leaves = clock(journey.optString("departure"))
        val firstRide = legs.firstOrNull(isRide)
        val before = legs.firstOrNull()?.takeUnless(isRide)?.let(::minutes)
            ?: firstRide?.let { between(leaves, clock(it.optString("departure"))) }?.takeIf { it > 0 }
        val middle = legs.drop(1).dropLast(1).filterNot(isRide).sumOf { minutes(it) ?: 0 }
        val after = legs.lastOrNull()?.takeUnless(isRide)?.let(::minutes)
            ?: (journey.optInt("walk_minutes") - (before ?: 0) - middle).takeIf { it > 0 }
        val parts = buildList {
            if (firstRide == null) return@buildList
            if (before != null || !isRide(legs.first())) add(walk(before))
            legs.forEachIndexed { i, leg ->
                when {
                    isRide(leg) -> add(ride(leg, legs.getOrNull(i + 1)?.takeIf(isRide)))
                    i > 0 && i < legs.lastIndex -> add(walk(minutes(leg)))
                }
            }
            if (after != null || !isRide(legs.last())) add(walk(after))
        }
        return mapOf(
            "departure" to leaves,
            "arrival" to clock(journey.optString("arrival")),
            "minutes" to journey.optInt("duration_minutes"),
            "day" to day,
            "legs" to parts,
        )
    }

    private fun walk(minutes: Int?): Map<String, Any?> = mapOf("kind" to "walk", "minutes" to minutes)

    /** A ride, and where it ends: its own stop, or the one that [next] leaves from. */
    private fun ride(leg: JSONObject, next: JSONObject?): Map<String, Any?> {
        val departure = clock(leg.optString("departure"))
        val arrival = clock(leg.optString("arrival"))
        val to = leg.optJSONObject("to") ?: next?.optJSONObject("from")
        return mapOf(
            "kind" to "ride",
            "line" to leg.optString("line"),
            "from" to leg.optJSONObject("from")?.optString("name").orEmpty(),
            "to" to to?.optString("name").orEmpty(),
            "departure" to departure,
            "arrival" to arrival,
            "minutes" to (minutes(leg) ?: between(departure, arrival)?.takeIf { it > 0 }),
        )
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }

    private fun minutes(leg: JSONObject): Int? = leg.optInt("minutes").takeIf { it > 0 }

    /** A time of the service day as a clock shows it: "24:40" is 00:40. Null for what is not a time. */
    private fun clock(time: String): String? = CLOCK.matchEntire(time.trim())?.let { m ->
        "%02d:%s".format(Locale.ROOT, m.groupValues[1].toInt() % HOURS_IN_DAY, m.groupValues[2])
    }

    /** The minutes from [start] to [end], over midnight too. */
    private fun between(start: String?, end: String?): Int? {
        if (start == null || end == null) return null
        return Math.floorMod(
            ChronoUnit.MINUTES.between(LocalTime.parse(start), LocalTime.parse(end)).toInt(),
            DAY_MINUTES,
        )
    }

    private val CLOCK = Regex("""(\d{1,2}):(\d{2})""")
    private const val DAY_MINUTES = 24 * 60

    /**
     * The day a trip leaves (U75). Moovidos gives the service day, which runs past midnight: a trip at 00:40 belongs to
     * the day before, and its time may be written "24:40". Such a trip leaves the next calendar day.
     */
    fun departureDay(serviceDay: LocalDate, departure: String, today: LocalDate): LocalDate {
        val hour = departure.substringBefore(':').toIntOrNull() ?: return serviceDay
        return when {
            hour >= HOURS_IN_DAY -> serviceDay.plusDays(1)
            hour < SERVICE_DAY_ENDS && serviceDay.isBefore(today) -> serviceDay.plusDays(1)
            else -> serviceDay
        }
    }

    private const val HOURS_IN_DAY = 24

    /** A service day's trips after midnight leave before this hour. */
    private const val SERVICE_DAY_ENDS = 5

    /** A line's directions: one sentence, or a line per company when several run a line by that number. */
    fun line(data: JSONObject, number: String): Map<String, Any?>? {
        val routes = data.optJSONArray("routes") ?: return null
        val list = (0 until routes.length()).mapNotNull { routes.optJSONObject(it) }
        if (list.isEmpty()) return null
        fun towards(route: JSONObject): List<String> {
            val directions = route.optJSONArray("directions") ?: JSONArray()
            return (0 until directions.length()).mapNotNull { directions.optJSONObject(it)?.optString("headsign") }
                .filter { it.isNotBlank() }.distinct().map { hebrewPrefix("ל", it) }
        }
        val text = if (list.size == 1) {
            val route = list[0]
            val towards = towards(route)
            val count = when (towards.size) {
                1 -> "כיוון אחד"
                2 -> "שני כיוונים"
                else -> "${towards.size} כיוונים"
            }
            "לקו $number של ${route.optString("agency")} $count: ${hebrewJoin(towards)}."
        } else {
            "יש ${list.size} קווים $number:\n" + list.joinToString("\n") { route ->
                "של ${route.optString("agency")}: ${hebrewJoin(towards(route))}"
            }
        }
        return mapOf(
            "line" to number,
            "agency" to list[0].optString("agency"),
            "count" to list.size,
            // A row for each direction of each company's line.
            "items" to list.flatMap { route ->
                val directions = route.optJSONArray("directions") ?: JSONArray()
                (0 until directions.length()).mapNotNull { directions.optJSONObject(it)?.optString("headsign") }
                    .filter { it.isNotBlank() }.distinct().map { headsign ->
                        mapOf(
                            "line" to number,
                            "headsign" to headsign,
                            "to" to hebrewPrefix("ל", headsign),
                            "agency" to route.optString("agency"),
                        )
                    }
            },
            "text" to text,
        )
    }
}
