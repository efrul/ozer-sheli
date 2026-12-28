package io.github.efrul.ozersheli.minyan

import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.platform.AppQueryChannel
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * A typed request, all the way to the app "מניינים" and back: the packs that the APK carries, `app.query`, and answers in
 * the envelope of `ozer-app-query/1`. The app itself is a stand-in that is installed in Robolectric.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class MinyanimAppTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(context, WidgetShots.clock, OzerDatabase::inMemory)
    private val now = LocalDateTime.parse("2026-12-28T11:00")
    private val asked = mutableListOf<JSONObject>()

    @After
    fun close() = graph.appScope.cancel()

    private fun install() {
        val packages = shadowOf(context.packageManager)
        packages.installPackage(
            PackageInfo().apply {
                packageName = APP
                applicationInfo = ApplicationInfo().apply { packageName = APP }
            },
        )
        val activity = ComponentName(APP, "$APP.QueryActivity")
        packages.addActivityIfNotPresent(activity)
        val filter = IntentFilter(AppQueryChannel.action(APP)).apply { addCategory(Intent.CATEGORY_DEFAULT) }
        packages.addIntentFilterForActivity(activity, filter)
    }

    /** What is answered to [text], with the app answering each question by [app]. */
    private fun answer(text: String, app: (JSONObject) -> String = { error("asked $it") }): Response = runBlocking {
        val response = async(Dispatchers.Default) { graph.engine.handle(Request(text, now = now)) }
        withTimeout(WAIT_MS) {
            while (!response.isCompleted) {
                shadowOf(context).nextStartedActivity?.takeIf { it.action == AppQueryChannel.action(APP) }?.let {
                    val query = JSONObject(it.getStringExtra(AppQueryChannel.EXTRA_QUERY)!!)
                    asked += query
                    IntentCompat.getParcelableExtra(it, AppQueryChannel.EXTRA_REPLY, PendingIntent::class.java)!!
                        .send(context, 0, Intent().putExtra(AppQueryChannel.EXTRA_RESULT, app(query)))
                }
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }
        response.await()
    }

    private fun said(response: Response) = (response as? Response.Done)?.say ?: error("$response")

    private fun keys(query: JSONObject) = query.keys().asSequence().toSet()

    @Test
    fun `a town is asked of the app, and its lines are the answer`() {
        install()
        val said = said(answer("מנחה בבני ברק עד שתיים") { FOUND })
        assertTrue(said, "מנחה ב-13:15 בזכור לאברהם" in said && "מנחה ב-13:30 בהיכל שלמה" in said)
        val query = asked.single()
        assertEquals("next", query.getString("type"))
        assertEquals("mincha", query.getString("prayer"))
        assertEquals("בני ברק", query.getString("place"))
        assertEquals("14:00", query.getString("until"))
        assertEquals(setOf("type", "prayer", "place", "until", "count"), keys(query))
    }

    @Test
    fun `a synagogue that was not saved is asked by its name after it was no place, on its day`() {
        install()
        val said = said(
            answer("מתי שחרית מחר בזכור לאברהם") {
                if (it.has("shul")) FOUND else """{"ok":false,"error":"not_found","message":"place"}"""
            },
        )
        assertTrue(said, "בזכור לאברהם" in said)
        assertEquals(listOf("זכור לאברהם", ""), asked.map { it.optString("place") })
        assertEquals("זכור לאברהם", asked.last().getString("shul"))
        assertEquals(setOf("20261229"), asked.map { it.getString("date") }.toSet())
    }

    @Test
    fun `with nothing saved the next one is of the app, and a refusal is said`() {
        install()
        assertTrue("מנחה ב-13:15" in said(answer("מתי מנחה הבאה") { FOUND }))
        assertEquals(setOf("type", "prayer", "count"), keys(asked.single()))
        assertTrue("אין לי אישור" in said(answer("מתי המניין הקרוב") { """{"ok":false,"error":"denied"}""" }))
        val unread = """{"ok":true,"data":{"minyanim":[],"unread":7}}"""
        assertTrue("עוד לא נקראו" in said(answer("איפה יש ערבית עכשיו") { unread }))
    }

    @Test
    fun `a saved synagogue answers by itself, and is asked by its name when it has no such prayer`() {
        install()
        runBlocking {
            graph.minyanim.save(
                Shul(name = "אוהל משה", createdAt = 0, updatedAt = 0),
                listOf(Minyan(shulId = 0, prayer = "mincha", minute = 13 * 60 + 15)),
            )
        }
        assertTrue("13:15" in said(answer("מתי מנחה באוהל משה")))
        assertTrue(asked.isEmpty())
        answer("מתי שחרית מחר באוהל משה") { FOUND }
        assertEquals("אוהל משה", asked.first().getString("place"))
    }

    @Test
    fun `without the app nothing is asked, and a town is not of the minyanim`() {
        assertFalse("מצאתי" in said(answer("מתי מנחה הבאה")))
        val response = answer("מנחה בבני ברק עד שתיים")
        assertFalse("$response", response is Response.Done && response.toString().contains("minyan.at"))
        assertTrue(asked.isEmpty())
    }

    private companion object {
        const val APP = "io.github.efrul.minyanim"
        const val WAIT_MS = 30_000L
        val FOUND = """
            {"ok":true,"type":"next","data":{"unread":0,"minyanim":[
              {"shul":"זכור לאברהם","time":"13:15","text":"מנחה ב-13:15 בזכור לאברהם"},
              {"shul":"היכל שלמה","time":"13:30","text":"מנחה ב-13:30 בהיכל שלמה"}]}}
        """.trimIndent()
    }
}
