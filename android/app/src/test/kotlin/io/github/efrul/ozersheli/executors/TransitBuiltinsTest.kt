package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.StopAnswer
import io.github.efrul.ozersheli.builtins.Locality
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Fix
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.MoovidosApi
import io.github.efrul.ozersheli.platform.PositionSource
import io.github.efrul.ozersheli.platform.TransitAnswer
import io.github.efrul.ozersheli.platform.TransitApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** The `transit.*` builtins over a fake Moovidos that answers as its API describes (interface version 1). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class TransitBuiltinsTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T08:00"))

    // transit.dial starts the dialer on the main thread, which Robolectric's paused looper would never run.
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    /** Answers each query type with [answers], and records the queries. */
    private class FakeMoovidos(private val answers: Map<String, String>, override val approved: Boolean = true) :
        TransitApi {
        val asked = mutableListOf<JSONObject>()

        override suspend fun query(query: JSONObject): TransitAnswer {
            asked += query
            return MoovidosApi.parse(answers[query.getString("type")] ?: """{"ok":false,"error":"not_found"}""")
        }
    }

    /** A ride that Moovidos said nothing about but where and when it starts. */
    private fun ride(line: String, from: String, to: String, departure: String) = mapOf(
        "kind" to "ride",
        "line" to line,
        "from" to from,
        "to" to to,
        "departure" to departure,
        "arrival" to null,
        "minutes" to null,
    )

    private val stop = """
        {"ok":true,"type":"stop","data":{"code":"2186","name":"סילבר/הדקל","address":"סילבר","lat":31.74,"lon":35.21,
         "dial":{"uri":"tel:033090300,12186%23*%23","number":"033090300,12186#*#"},
         "lines":[
          {"line":"74","agency":"סופרבוס","directions":[
            {"headsign":"רמות","departures":[{"time":"09:10","in_minutes":70}]}]},
          {"line":"71","agency":"סופרבוס","directions":[
            {"headsign":"גילה","departures":[{"time":"08:04","in_minutes":4},{"time":"08:19","in_minutes":19}]},
            {"headsign":"רמות","departures":[{"time":"05:42","in_minutes":1302}]}]}
         ]}}
    """.trimIndent()

    @Test
    fun `departures, the soonest first, with tomorrow's when today has none`() = runTest {
        val moovidos = FakeMoovidos(mapOf("stop" to stop))
        val result = TransitDepartures(moovidos).invoke(mapOf("stop" to "2186"), context)
        assertTrue(result.ok)
        assertEquals(
            "בתחנה סילבר/הדקל:\n" +
                "קו 71 לגילה: בעוד 4 דקות (08:04), ואחריו ב-08:19\n" +
                "קו 74 לרמות: ב-09:10\n" +
                "קו 71 לרמות: מחר ב-05:42",
            result.data["text"],
        )
        assertEquals("tel:033090300,12186%23*%23", result.data["dial"])
        assertEquals(2, moovidos.asked.single().getInt("departures"))
    }

    /** "ב-14:33, ואחריו ב-12:43": the last bus of today, and the first of tomorrow, which was not said. */
    @Test
    fun `after today's last departure the next is tomorrow's`() = runTest {
        fun answer(next: Int) = """
            {"ok":true,"data":{"code":"2186","name":"הדקל","lines":[
             {"line":"53","directions":[{"headsign":"רמות","departures":[
              {"time":"09:33","in_minutes":93},{"time":"07:43","in_minutes":$next},{"time":"08:13","in_minutes":${next + 30}}]}]}]}}
        """.trimIndent()
        // Counted from now, or as if it had been this morning.
        for (minutes in listOf(1423, -17)) {
            val moovidos = FakeMoovidos(mapOf("stop" to answer(minutes)))
            val result = TransitDepartures(moovidos).invoke(mapOf("stop" to "2186"), context)
            assertEquals("בתחנה הדקל:\nקו 53 לרמות: ב-09:33, ואחריו מחר ב-07:43", result.data["text"])
            val row = (result.data["items"] as List<*>).single() as Map<*, *>
            assertEquals("לפי הלוח · ואז מחר 07:43, 08:13", row["detail"])
            val all = result.data["departures"] as List<*>
            assertEquals(listOf("09:33", "מחר 07:43", "מחר 08:13"), all.map { (it as Map<*, *>)["eta"] })
        }
    }

    @Test
    fun `one line's departures, and a stop found by its name`() = runTest {
        val search = """{"ok":true,"data":{"stops":[{"code":"2186","name":"סילבר/הדקל"}]}}"""
        val moovidos = FakeMoovidos(mapOf("stop" to stop, "search" to search))
        val result = TransitDepartures(moovidos).invoke(mapOf("stop" to "סילבר", "line" to "74"), context)
        assertEquals("בתחנה סילבר/הדקל:\nקו 74 לרמות: ב-09:10", result.data["text"])
        assertEquals("74 סילבר", moovidos.asked.first().getString("q"))
        assertEquals("2186", moovidos.asked.last().getString("code"))
    }

    @Test
    fun `the departures of several lines`() = runTest {
        val moovidos = FakeMoovidos(mapOf("stop" to stop))
        val both = TransitDepartures(moovidos).invoke(mapOf("stop" to "2186", "line" to "74 ו-18"), context)
        assertEquals("בתחנה סילבר/הדקל:\nקו 74 לרמות: ב-09:10", both.data["text"])
        val none = TransitDepartures(moovidos).invoke(mapOf("stop" to "2186", "line" to "18 32"), context)
        assertEquals("בתחנה סילבר/הדקל אין יציאות קרובות של קווים 18 ו-32.", none.data["text"])
    }

    /** "קו 74 בסילבר": of a name that the assistant does not know, the letter before it is taken for a part of it. */
    @Test
    fun `a stop that is not found is looked for without the letter before its name`() = runTest {
        val asked = mutableListOf<String>()
        val moovidos = object : TransitApi {
            override val approved = true

            override suspend fun query(query: JSONObject): TransitAnswer = MoovidosApi.parse(
                if (query.getString("type") == "stop") {
                    stop
                } else {
                    asked += query.getString("q")
                    val found = if (asked.last() == "74 סילבר") """{"code":"2186","name":"סילבר/הדקל"}""" else ""
                    """{"ok":true,"data":{"stops":[$found]}}"""
                },
            )
        }
        val names = mutableListOf<String>()
        val departures = TransitDepartures(moovidos) { names += it }
        val result = departures.invoke(mapOf("stop" to "בסילבר", "line" to "74"), context)
        assertEquals(listOf("סילבר", "סילבר/הדקל"), names)
        assertEquals("בתחנה סילבר/הדקל:\nקו 74 לרמות: ב-09:10", result.data["text"])
        assertEquals(listOf("74 בסילבר", "74 סילבר"), asked)
        // A name that only begins with such a letter is found as it is, or not at all.
        asked.clear()
        assertFalse(TransitDepartures(moovidos).invoke(mapOf("stop" to "מלון"), context).ok)
        assertEquals(listOf("מלון", "לון"), asked)
    }

    @Test
    fun `nearby stops by point or by a place Moovidos resolves`() = runTest {
        val nearby = """
            {"ok":true,"data":{"stops":[
              {"code":"1","name":"יפו/כיכר ציון","address":"יפו","distance_m":118,"lines":["1","3","5","13","18","21","32"]},
              {"code":"2","name":"בן יהודה","distance_m":1430,"lines":["74"]}]}}
        """.trimIndent()
        val resolve = """{"ok":true,"data":{"places":[{"kind":"place","name":"כיכר ציון","lat":31.78,"lon":35.22}]}}"""
        val moovidos = FakeMoovidos(mapOf("nearby" to nearby, "resolve" to resolve))
        val result = TransitNearby(moovidos).invoke(mapOf("place" to "כיכר ציון"), context)
        assertEquals(
            "התחנות הקרובות:\nיפו/כיכר ציון, 120 מ׳: קווים 1, 3, 5, 13, 18 ועוד 2\nבן יהודה, 1.4 ק״מ: קו 74",
            result.data["text"],
        )
        assertEquals(31.78, moovidos.asked.last().getDouble("lat"), 0.0)
        assertEquals("1", result.data["code"])

        val byPoint = TransitNearby(moovidos).invoke(mapOf("lat" to "31.77670", "lon" to "35.23450"), context)
        assertTrue(byPoint.ok)
        assertEquals(31.7767, moovidos.asked.last().getDouble("lat"), 0.0)
    }

    @Test
    fun `a route with a transfer, from the phone's position`() = runTest {
        val route = """
            {"ok":true,"data":{"from":{"name":"המיקום הנוכחי"},"to":{"name":"הר הצופים"},"date":"20261218",
             "journeys":[{"departure":"08:10","arrival":"08:53","duration_minutes":43,"transfers":1,"walk_minutes":6,
              "legs":[
               {"type":"walk"},
               {"type":"ride","line":"71","from":{"name":"סילבר"},"departure":"08:14"},
               {"type":"ride","line":"68","from":{"name":"המרכז"},"departure":"08:31"}]}]}}
        """.trimIndent()
        val moovidos = FakeMoovidos(mapOf("route" to route))
        val result = TransitRoute(moovidos)
            .invoke(mapOf("to" to "הר הצופים", "lat" to "31.74", "lon" to "35.21", "time" to "08:00"), context)
        assertEquals(
            "הדרך המומלצת:\nקו 71 מסילבר ב-08:14\nואז קו 68 מהמרכז ב-08:31\n" +
                "מגיעים ב-08:53, אחרי 43 דקות, עם החלפה אחת, ו-6 דקות הליכה.",
            result.data["text"],
        )
        val asked = moovidos.asked.single()
        assertEquals(31.74, asked.getJSONObject("from").getDouble("lat"), 0.0)
        assertEquals("הר הצופים", asked.getJSONObject("to").getString("text"))
        assertEquals("08:00", asked.getString("time"))
    }

    @Test
    fun `an empty start is none, and an empty position too`() = runTest {
        // The trip home sends both, for only one of them is known (skills/app.moovidos, moovidos.route_to_saved).
        val moovidos = FakeMoovidos(emptyMap())
        val trip = TransitRoute(moovidos)
        trip.invoke(mapOf("from" to "", "to" to "גילה", "lat" to "31.74", "lon" to "35.21", "arrive_by" to ""), context)
        trip.invoke(mapOf("from" to "אשקלון", "to" to "גילה", "lat" to "", "lon" to "", "time" to ""), context)
        val (here, there) = moovidos.asked
        assertEquals(31.74, here.getJSONObject("from").getDouble("lat"), 0.0)
        assertFalse(here.has("arrive_by"))
        assertEquals("אשקלון", there.getJSONObject("from").getString("text"))
        assertFalse(there.has("time"))
    }

    @Test
    fun `a route on another day says which, and none found fails`() = runTest {
        val tomorrow = """
            {"ok":true,"data":{"date":"20261219","journeys":[{"departure":"09:00","arrival":"09:20",
             "duration_minutes":20,"transfers":0,"legs":[{"type":"ride","line":"1","from":{"name":"הכותל"},"departure":"09:00"}]}]}}
        """.trimIndent()
        val moovidos = FakeMoovidos(mapOf("route" to tomorrow))
        val result = TransitRoute(moovidos)
            .invoke(mapOf("to" to "גילה", "from" to "הכותל", "date" to "2026-12-19T09:00"), context)
        assertEquals(
            "הדרך המומלצת מחר:\nקו 1 מהכותל ב-09:00\nמגיעים ב-09:20, אחרי 20 דקות, בלי החלפות.",
            result.data["text"],
        )
        assertEquals("20261219", moovidos.asked.single().getString("date"))

        val none = FakeMoovidos(mapOf("route" to """{"ok":true,"data":{"journeys":[]}}"""))
        assertFalse(TransitRoute(none).invoke(mapOf("to" to "גילה", "from" to "הכותל"), context).ok)
        val unknown = FakeMoovidos(mapOf("route" to """{"ok":false,"error":"to_not_found"}"""))
        assertEquals(
            "moovidos: to_not_found",
            TransitRoute(unknown).invoke(mapOf("to" to "אאא", "from" to "הכותל"), context).error,
        )
    }

    /** What a tap on a line at a stop asks, and what its button does. */
    private fun asks(line: String) = mapOf(
        "request" to "קו $line תחנה 2186",
        "call" to "להתקשר למוקד הקווים של קו $line בתחנה 2186",
    )

    /** From the trial of 2026-12-25: to choose a line or a stop from the answer, and to call the centre from there. */
    @Test
    fun `one line at a stop has more of its departures, and its stops around say how to call about it`() = runTest {
        val one = """{"ok":true,"data":{"code":"2186","name":"סילבר/הדקל","dial":{"uri":"tel:1"},"lines":[
            {"line":"71","directions":[{"headsign":"גילה","departures":[{"time":"08:04","in_minutes":4},
             {"time":"08:19","in_minutes":19},{"time":"08:34","in_minutes":34},{"time":"08:49","in_minutes":49}]}]}]}}"""
        val moovidos = FakeMoovidos(mapOf("stop" to one))
        val data = TransitDepartures(moovidos).invoke(mapOf("stop" to "2186", "line" to "71"), context).data
        assertEquals(5, moovidos.asked.single().getInt("departures"))
        val item = (data["items"] as List<*>).single() as Map<*, *>
        assertEquals("לפי הלוח · ואז 08:19, 08:34, 08:49", item["detail"])
        assertNull("it is the line that was asked about", item["request"])
        assertEquals("להתקשר למוקד הקווים של קו 71 בתחנה 2186", item["call"])
        assertEquals("להתקשר למוקד הקווים של תחנה 2186", data["call"])
        val answer = checkNotNull(StopAnswer.of(data))
        assertEquals("08:19, 08:34, 08:49", answer.lines.single().then)

        // A train station has no such centre.
        val station = FakeMoovidos(mapOf("stop" to one.replace(""""dial":{"uri":"tel:1"},""", "")))
        val train = TransitDepartures(station).invoke(mapOf("stop" to "2186"), context).data
        assertNull(train["call"])
        assertNull(((train["items"] as List<*>).single() as Map<*, *>)["call"])

        val nearby = """{"ok":true,"data":{"stops":[{"code":"1","name":"יפו","distance_m":118,"lines":["1","71"]},
            {"code":"2","name":"הדקל","distance_m":240,"lines":["3"]}]}}"""
        val stops = TransitNearby(FakeMoovidos(mapOf("nearby" to nearby)))
            .invoke(mapOf("lat" to "31.78", "lon" to "35.22", "line" to "71", "limit" to "10"), context).data
        assertEquals("התחנות הקרובות של קו 71:\nיפו, 120 מ׳", stops["text"])
        val stop = (stops["items"] as List<*>).single() as Map<*, *>
        assertEquals("קו 71 תחנה 1", stop["request"])
        assertEquals("להתקשר למוקד הקווים של קו 71 בתחנה 1", stop["call"])
    }

    @Test
    fun `the items behind the rows of departures, nearby stops, a route and a line`() = runTest {
        val departures = TransitDepartures(FakeMoovidos(mapOf("stop" to stop))).invoke(mapOf("stop" to "2186"), context)
        assertEquals(
            listOf(
                mapOf(
                    "line" to "71",
                    "headsign" to "גילה",
                    "to" to "לגילה",
                    "eta" to "4 דק׳",
                    "detail" to "לפי הלוח · ואז 08:19",
                ) + asks("71"),
                mapOf("line" to "74", "headsign" to "רמות", "to" to "לרמות", "eta" to "09:10", "detail" to "לפי הלוח") +
                    asks("74"),
                mapOf(
                    "line" to "71",
                    "headsign" to "רמות",
                    "to" to "לרמות",
                    "eta" to "מחר 05:42",
                    "detail" to "לפי הלוח",
                ) + asks("71"),
            ),
            departures.data["items"],
        )
        // The "זמנים" of the stop: a row for each departure, the soonest first.
        assertEquals(
            listOf("71 08:04 4 דק׳", "71 08:19 19 דק׳", "74 09:10 09:10", "71 05:42 מחר 05:42"),
            (departures.data["departures"] as List<*>).map {
                val d = it as Map<*, *>
                "${d["line"]} ${d["time"]} ${d["eta"]}"
            },
        )
        val nearby = """{"ok":true,"data":{"stops":[{"code":"1","name":"יפו/כיכר ציון","distance_m":118,"lines":["1","3"]},
            {"code":"2","name":"בן יהודה","distance_m":1430}]}}"""
        val stops = TransitNearby(FakeMoovidos(mapOf("nearby" to nearby)))
            .invoke(mapOf("lat" to "31.78", "lon" to "35.22"), context)
        assertEquals(
            listOf(
                mapOf(
                    "code" to "1",
                    "name" to "יפו/כיכר ציון",
                    "detail" to "120 מ׳ · קווים 1 ו-3",
                    "request" to "תחנה 1",
                    "call" to "להתקשר למוקד הקווים של תחנה 1",
                ),
                mapOf(
                    "code" to "2",
                    "name" to "בן יהודה",
                    "detail" to "1.4 ק״מ",
                    "request" to "תחנה 2",
                    "call" to "להתקשר למוקד הקווים של תחנה 2",
                ),
            ),
            stops.data["items"],
        )
        // Only the stops that a line goes through, among the ten nearest; and when there is none, that is what is said.
        val around = FakeMoovidos(mapOf("nearby" to nearby))
        val here = mapOf("lat" to "31.78", "lon" to "35.22", "limit" to "1")
        assertEquals("1", TransitNearby(around).invoke(here + ("line" to "3"), context).data["code"])
        assertEquals(10, around.asked.single().getInt("limit"))
        assertEquals("moovidos: no_line", TransitNearby(around).invoke(here + ("line" to "71"), context).error)
        val route = """{"ok":true,"data":{"to":{"name":"הר הצופים"},"journeys":[{"departure":"08:10","arrival":"08:53",
            "duration_minutes":43,"transfers":1,"legs":[{"type":"walk"},
            {"type":"ride","line":"71","from":{"name":"סילבר"},"departure":"08:14"},
            {"type":"ride","line":"68","from":{"name":"המרכז"},"departure":"08:31"}]}]}}"""
        val trip = TransitRoute(FakeMoovidos(mapOf("route" to route)))
            .invoke(mapOf("to" to "הר הצופים", "from" to "סילבר"), context)
        assertEquals(
            listOf(
                mapOf("line" to "71", "from" to "סילבר", "departure" to "08:14"),
                mapOf("line" to "68", "from" to "המרכז", "departure" to "08:31"),
            ),
            trip.data["items"],
        )
        // The trip on a time line: the walk from when it leaves, each ride, and the arrival.
        assertEquals(
            listOf(
                mapOf("kind" to "walk", "time" to "08:10", "title" to "הליכה לסילבר"),
                mapOf("kind" to "ride", "line" to "71", "time" to "08:14", "title" to "קו 71 מסילבר"),
                mapOf("kind" to "ride", "line" to "68", "time" to "08:31", "title" to "קו 68 מהמרכז"),
                mapOf("kind" to "arrive", "time" to "08:53", "title" to "הר הצופים"),
            ),
            trip.data["steps"],
        )
        // The same as the sheet draws it: a walk that Moovidos gave no minutes for is as long as the wait for the bus.
        assertEquals(
            listOf(
                mapOf(
                    "departure" to "08:10",
                    "arrival" to "08:53",
                    "minutes" to 43,
                    "day" to null,
                    "legs" to listOf(
                        mapOf("kind" to "walk", "minutes" to 4),
                        ride("71", "סילבר", "המרכז", "08:14"),
                        ride("68", "המרכז", "", "08:31"),
                    ),
                ),
            ),
            trip.data["trips"],
        )
        val two = """{"ok":true,"data":{"routes":[
            {"line":"1","agency":"אגד","directions":[{"headsign":"הר נוף"}]},
            {"line":"1","agency":"דן","directions":[{"headsign":"בני ברק"}]}]}}"""
        val line = TransitLine(FakeMoovidos(mapOf("line" to two))).invoke(mapOf("line" to "1"), context)
        assertEquals(
            listOf(
                mapOf("line" to "1", "headsign" to "הר נוף", "to" to "להר נוף", "agency" to "אגד"),
                mapOf("line" to "1", "headsign" to "בני ברק", "to" to "לבני ברק", "agency" to "דן"),
            ),
            line.data["items"],
        )
    }

    @Test
    fun `a trip after midnight is today's, though Moovidos gives the service day before (U75)`() {
        val today = LocalDate.parse("2026-12-21")
        val yesterday = today.minusDays(1)
        assertEquals(today, TransitText.departureDay(yesterday, "00:40", today))
        assertEquals(today, TransitText.departureDay(yesterday, "24:40", yesterday))
        assertEquals(today.plusDays(1), TransitText.departureDay(today, "24:15", today))
        assertEquals(today, TransitText.departureDay(today, "08:10", today))
        assertEquals(today.plusDays(1), TransitText.departureDay(today.plusDays(1), "09:00", today))
        val route = """{"ok":true,"data":{"to":{"name":"הר הצופים"},"date":"20261220",
            "journeys":[{"departure":"00:40","arrival":"01:05","duration_minutes":25,"transfers":0,
            "legs":[{"type":"ride","line":"71","from":{"name":"סילבר"},"departure":"00:40"}]}]}}"""
        val text = TransitText.route(JSONObject(route).getJSONObject("data"), today)?.get("text") as String
        assertTrue(text, text.startsWith("הדרך המומלצת:\n"))
    }

    @Test
    fun `a line's directions, and every company's when several run it`() = runTest {
        val one = """{"ok":true,"data":{"routes":[{"line":"71","agency":"סופרבוס",
            "directions":[{"headsign":"גילה"},{"headsign":"רמות"}]}]}}"""
        assertEquals(
            "לקו 71 של סופרבוס שני כיוונים: לגילה ולרמות.",
            TransitLine(FakeMoovidos(mapOf("line" to one))).invoke(mapOf("line" to "71"), context).data["text"],
        )
        val two = """{"ok":true,"data":{"routes":[
            {"line":"1","agency":"אגד","directions":[{"headsign":"הר נוף"}]},
            {"line":"1","agency":"דן","directions":[{"headsign":"בני ברק"},{"headsign":"תל אביב"}]}]}}"""
        assertEquals(
            "יש 2 קווים 1:\nשל אגד: להר נוף\nשל דן: לבני ברק ולתל אביב",
            TransitLine(FakeMoovidos(mapOf("line" to two))).invoke(mapOf("line" to "1"), context).data["text"],
        )
    }

    @Test
    fun `the call center for several lines, all lines, by the dialer or a call right away`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dialer = ComponentName("com.example.dialer", "com.example.dialer.Dial")
        val packages = shadowOf(app.packageManager)
        packages.addActivityIfNotPresent(dialer)
        for (action in listOf(Intent.ACTION_DIAL, Intent.ACTION_CALL)) {
            val filter = IntentFilter(action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("tel")
            }
            packages.addIntentFilterForActivity(dialer, filter)
        }
        val dial = """
            {"ok":true,"data":{"code":"2186","name":"סילבר",
             "uri":"tel:033090300,12186%2371*74%23","number":"033090300,12186#71*74#"}}
        """.trimIndent()
        val moovidos = FakeMoovidos(mapOf("dial" to dial))

        val several = TransitDial(app, moovidos).invoke(mapOf("stop" to "2186", "line" to " 71 ו-74"), context)
        assertTrue(several.error, several.ok)
        assertEquals("71*74", moovidos.asked.last().getString("line"))
        assertEquals("קווים 71 ו-74", several.data["lines"])
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_DIAL, opened.action)
        assertEquals("tel:033090300,12186%2371*74%23", opened.dataString)

        val all = TransitDial(app, moovidos).invoke(mapOf("stop" to "2186", "line" to " "), context)
        assertFalse("all the lines: no line in the query", moovidos.asked.last().has("line"))
        assertEquals("כל הקווים", all.data["lines"])
        shadowOf(app).nextStartedActivity

        // A call right away needs CALL_PHONE: without it the card asks for it, and Moovidos is not even asked.
        val asked = moovidos.asked.size
        val denied = TransitDial(app, moovidos).invoke(mapOf("stop" to "2186", "direct" to true), context)
        assertEquals(Manifest.permission.CALL_PHONE, MissingAccess.permission(denied.error))
        assertEquals(asked, moovidos.asked.size)

        shadowOf(app).grantPermissions(Manifest.permission.CALL_PHONE)
        val callNow = mapOf("stop" to "2186", "line" to "71", "direct" to true)
        val called = TransitDial(app, moovidos).invoke(callNow, context)
        assertTrue(called.error, called.ok)
        assertEquals(Intent.ACTION_CALL, shadowOf(app).nextStartedActivity.action)
        assertEquals("71", moovidos.asked.last().getString("line"))
    }

    @Test
    fun `Moovidos's answers and refusals are read as its API describes`() {
        val ok = MoovidosApi.parse("""{"ok":true,"type":"info","id":7,"data":{"api_version":1}}""")
        assertEquals(1, (ok as TransitAnswer.Ok).data.getInt("api_version"))
        assertEquals(TransitAnswer.Failed("denied"), MoovidosApi.parse("""{"ok":false,"error":"denied"}"""))
        assertEquals(TransitAnswer.Failed("internal"), MoovidosApi.parse("not json"))
        assertEquals(TransitAnswer.Failed("internal"), MoovidosApi.parse(null))
    }

    @Test
    fun `where am I adds the nearest stop only once Moovidos has approved the assistant`() = runTest {
        val position = object : PositionSource {
            override suspend fun current() = PositionSource.Result.Found(Fix(31.76904, 35.21633, 10f, 0))
        }
        val places = listOf(Locality("ירושלים", 31.76904, 35.21633, 971_800))
        val nearby = """
            {"ok":true,"data":{"stops":[{"code":"1","name":"יפו/כיכר ציון","address":"יפו 40","distance_m":84}]}}
        """.trimIndent()

        val approved = FakeMoovidos(mapOf("nearby" to nearby), approved = true)
        val text = LocationHere(position, approved) { places }.invoke(emptyMap(), context).data["text"]
        assertEquals("המיקום: ירושלים.\nהתחנה הקרובה: יפו/כיכר ציון (יפו 40), 80 מ׳.", text)

        val notYet = FakeMoovidos(mapOf("nearby" to nearby), approved = false)
        assertEquals(
            "המיקום: ירושלים.",
            LocationHere(position, notYet) {
                places
            }.invoke(emptyMap(), context).data["text"],
        )
        assertTrue("never asks before approval", notYet.asked.isEmpty())
    }
}
