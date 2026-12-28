package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.AppAnswer
import io.github.efrul.ozersheli.platform.AppQueries
import io.github.efrul.ozersheli.platform.AppQueryChannel
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `app.query` over a fake app that answers in `ozer-app-query/1`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AppQueryBuiltinTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T08:00"))

    /** Answers every query with [answer], and records what was asked. */
    private class FakeApps(private val answer: String) : AppQueries {
        val asked = mutableListOf<Pair<String, JSONObject>>()

        override fun approved(app: String) = true

        override suspend fun query(app: String, query: JSONObject): AppAnswer {
            asked += app to query
            return AppQueryChannel.parse(answer)
        }
    }

    @Test
    fun `the arguments are the query, and the answer's fields are the result's`() = runTest {
        val apps =
            FakeApps("""{"ok":true,"type":"stop","data":{"name":"סילבר","code":"2186","dial":{"number":"03"}}}""")
        val args = mapOf(
            "app" to DATA,
            "type" to "stop",
            "code" to "2186",
            "departures" to 2L,
            "when" to null,
            "to" to "",
        )
        val result = AppQuery(apps).invoke(args, context)
        assertTrue(result.error, result.ok)
        val (app, query) = apps.asked.single()
        assertEquals(DATA, app)
        assertEquals("stop", query.getString("type"))
        assertEquals("2186", query.getString("code"))
        assertEquals(2, query.getInt("departures"))
        assertFalse("its own arguments stay out of the query", query.has("app"))
        assertFalse("an empty argument is left out", query.has("when"))
        assertFalse("and so is a blank one", query.has("to"))
        assertEquals("סילבר", result.data["name"])
        assertEquals(mapOf("number" to "03"), result.data["dial"])
        assertEquals(DATA, result.data["app"])
        assertEquals("stop", result.data["type"])
        assertFalse(result.data.containsKey("text"))
    }

    @Test
    fun `lists and objects in the arguments go into the query as JSON`() = runTest {
        val apps = FakeApps("""{"ok":true,"data":{}}""")
        AppQuery(apps).invoke(
            mapOf("app" to DATA, "type" to "route", "to" to mapOf("stop" to "3523"), "lines" to listOf("71", "74")),
            context,
        )
        val query = apps.asked.single().second
        assertEquals("3523", query.getJSONObject("to").getString("stop"))
        assertEquals("74", query.getJSONArray("lines").getString(1))
    }

    @Test
    fun `a list in the answer is read as a title and a line per item`() = runTest {
        val stops = (1..7).joinToString(",") {
            """{"name":"תחנה $it","distance_m":${it * 100}.0,"lines":["$it","1$it"]}"""
        }
        val apps = FakeApps("""{"ok":true,"data":{"stops":[$stops]}}""")
        val args = mapOf(
            "app" to DATA,
            "type" to "nearby",
            "list" to "stops",
            // A pack writes {{name}}: the template engine turns doubled braces into single ones.
            "line" to "{name}, {distance_m} מ׳: קווים {lines}{missing}",
            "title" to "התחנות הקרובות:",
            "limit" to 2L,
        )
        val result = AppQuery(apps).invoke(args, context)
        assertEquals("התחנות הקרובות:\nתחנה 1, 100 מ׳: קווים 1, 11\nתחנה 2, 200 מ׳: קווים 2, 12", result.data["text"])
        assertEquals(7, result.data["count"])
        assertFalse("list, line, title and limit are the builtin's", apps.asked.single().second.has("list"))
        val five = AppQuery(apps).invoke(args - "limit" - "title", context).data["text"] as String
        assertEquals(5, five.lines().size)
    }

    @Test
    fun `a failure carries the app's error`() = runTest {
        val denied = AppQuery(FakeApps("""{"ok":false,"error":"denied"}""")).invoke(
            mapOf("app" to DATA, "type" to "info"),
            context,
        )
        assertFalse(denied.ok)
        assertEquals("app.query: denied", denied.error)
        val missing = AppQuery(FakeApps("{}")).invoke(mapOf("type" to "info"), context)
        assertEquals("missing app", missing.error)
    }

    private companion object {
        const val DATA = "com.example.data"
    }
}
