package io.github.efrul.ozersheli.platform

import android.app.Activity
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The assistant's side of `ozer-app-query/1` (docs/skills-system/app-query.md), against an app that answers. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AppQueryChannelTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun install(withQuery: Boolean) {
        val pm = shadowOf(app.packageManager)
        pm.installPackage(
            PackageInfo().apply {
                packageName = DATA
                applicationInfo = ApplicationInfo().apply { packageName = DATA }
            },
        )
        if (withQuery) {
            val activity = ComponentName(DATA, "$DATA.QueryActivity")
            pm.addActivityIfNotPresent(activity)
            val filter = IntentFilter(AppQueryChannel.action(DATA)).apply { addCategory(Intent.CATEGORY_DEFAULT) }
            pm.addIntentFilterForActivity(activity, filter)
        }
    }

    /** What the app received: the query, and the PendingIntent to answer through. */
    private fun received(): Pair<JSONObject, PendingIntent> {
        val started = shadowOf(app).nextStartedActivity
        assertEquals("$DATA.action.QUERY", started.action)
        assertEquals(DATA, started.`package`)
        val reply = IntentCompat.getParcelableExtra(started, AppQueryChannel.EXTRA_REPLY, PendingIntent::class.java)!!
        return JSONObject(started.getStringExtra(AppQueryChannel.EXTRA_QUERY)!!) to reply
    }

    /** The app answers as the contract says: the result is filled into the asker's PendingIntent. */
    private fun answer(reply: PendingIntent, result: String) {
        reply.send(app, 0, Intent().putExtra(AppQueryChannel.EXTRA_RESULT, result))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `the answer comes back through the reply, and the app is remembered as approved`() = runTest {
        install(withQuery = true)
        val channel = AppQueryChannel(app)
        assertFalse(channel.approved(DATA))
        val asking = async { channel.query(DATA, JSONObject().put("type", "info").put("id", 7)) }
        runCurrent()
        val (query, reply) = received()
        assertEquals("info", query.getString("type"))
        assertEquals(7, query.getInt("id"))
        answer(reply, """{"ok":true,"type":"info","id":7,"data":{"api_version":1}}""")
        val ok = asking.await() as AppAnswer.Ok
        assertEquals(1, ok.data.getInt("api_version"))
        assertTrue(channel.approved(DATA))
    }

    @Test
    fun `a refusal is the app's error, and the app is no longer approved`() = runTest {
        install(withQuery = true)
        val channel = AppQueryChannel(app)
        app.getSharedPreferences("app_queries", 0).edit().putBoolean(DATA, true).commit()
        val asking = async { channel.query(DATA, JSONObject().put("type", "info")) }
        runCurrent()
        answer(received().second, """{"ok":false,"error":"denied","message":"the user said no"}""")
        assertEquals(AppAnswer.Failed("denied"), asking.await())
        assertFalse(channel.approved(DATA))
    }

    @Test
    fun `no answer in time is a timeout`() = runTest {
        install(withQuery = true)
        val asking = async { AppQueryChannel(app).query(DATA, JSONObject().put("type", "info")) }
        runCurrent()
        received()
        advanceTimeBy(45_001)
        assertEquals(AppAnswer.Failed(AppQueryChannel.TIMEOUT), asking.await())
    }

    /** The app "מניינים" did this to a copy of the assistant that it did not know: 45 seconds of thinking for nothing. */
    @Test
    fun `an app whose window closes with no answer is not waited for`() = runTest {
        install(withQuery = true)
        val ours = Robolectric.buildActivity(Activity::class.java).setup()
        val asking = async { AppQueryChannel(app).query(DATA, JSONObject().put("type", "info")) }
        runCurrent()
        received()
        ours.pause()
        advanceTimeBy(20_000)
        runCurrent()
        assertFalse("its window still asks the user", asking.isCompleted)

        ours.resume()
        advanceTimeBy(2_001)
        assertEquals(AppAnswer.Failed(AppQueryChannel.TIMEOUT), asking.await())
    }

    /** When the phone turns, Android builds our screen anew under its window, and that one is in front for a moment. */
    @Test
    fun `turning the phone while its window asks the user closes nothing`() = runTest {
        install(withQuery = true)
        val ours = Robolectric.buildActivity(Activity::class.java).setup()
        val asking = async { AppQueryChannel(app).query(DATA, JSONObject().put("type", "info")) }
        runCurrent()
        val reply = received().second
        ours.pause().resume()
        runCurrent()
        ours.pause()
        advanceTimeBy(20_000)
        runCurrent()
        assertFalse("its window still asks the user", asking.isCompleted)
        answer(reply, """{"ok":true,"data":{"api_version":1}}""")
        assertTrue(asking.await() is AppAnswer.Ok)
    }

    /** The window closes a moment before the broadcast with the answer comes. */
    @Test
    fun `an answer that comes just after the window closed counts`() = runTest {
        install(withQuery = true)
        val ours = Robolectric.buildActivity(Activity::class.java).setup()
        val asking = async { AppQueryChannel(app).query(DATA, JSONObject().put("type", "info")) }
        runCurrent()
        val reply = received().second
        ours.pause().resume()
        advanceTimeBy(500)
        answer(reply, """{"ok":true,"data":{"api_version":1}}""")
        assertTrue(asking.await() is AppAnswer.Ok)
    }

    @Test
    fun `an app that is missing, or does not answer queries, is not asked`() = runTest {
        val channel = AppQueryChannel(app)
        assertEquals(AppAnswer.Failed(AppQueryChannel.NOT_INSTALLED), channel.query(DATA, JSONObject()))
        install(withQuery = false)
        assertEquals(AppAnswer.Failed(AppQueryChannel.NOT_SUPPORTED), channel.query(DATA, JSONObject()))
        assertEquals(null, shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `an answer is read as the contract's envelope`() {
        val ok = AppQueryChannel.parse("""{"ok":true,"data":{"name":"א"}}""") as AppAnswer.Ok
        assertEquals("א", ok.data.getString("name"))
        assertEquals(0, (AppQueryChannel.parse("""{"ok":true}""") as AppAnswer.Ok).data.length())
        assertEquals(AppAnswer.Failed("not_found"), AppQueryChannel.parse("""{"ok":false,"error":"not_found"}"""))
        assertEquals(AppAnswer.Failed("internal"), AppQueryChannel.parse("""{"ok":false}"""))
        assertEquals(AppAnswer.Failed("internal"), AppQueryChannel.parse("not json"))
        assertEquals(AppAnswer.Failed("internal"), AppQueryChannel.parse(null))
    }

    @Test
    fun `moovidos is asked through the same channel`() = runTest {
        val asked = mutableListOf<Pair<String, JSONObject>>()
        val apps = object : AppQueries {
            override fun approved(app: String) = app == MoovidosApi.PACKAGE

            override suspend fun query(app: String, query: JSONObject): AppAnswer {
                asked += app to query
                return AppAnswer.Failed("rate_limited")
            }
        }
        val moovidos = MoovidosApi(apps)
        assertTrue(moovidos.approved)
        assertEquals(TransitAnswer.Failed("rate_limited"), moovidos.query(JSONObject().put("type", "stop")))
        assertEquals(MoovidosApi.PACKAGE, asked.single().first)
        assertEquals("ari.moovidos.com", MoovidosApi.PACKAGE)
    }

    private companion object {
        const val DATA = "com.example.data"
    }
}
