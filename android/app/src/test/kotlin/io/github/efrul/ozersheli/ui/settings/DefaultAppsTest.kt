package io.github.efrul.ozersheli.ui.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.ui.settings.DefaultAppChoice.Current
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "ברירות מחדל" (U28), from the packs the APK carries: a row for each kind, with the keys the engine keeps answers in. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class DefaultAppsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, databaseFactory = OzerDatabase::inMemory)
    private val registry = EngineFactory(app.assets, graph.packStore).loadRegistry().registry

    @Test
    fun `a row for each kind, keyed as the engine keeps the answer`() {
        val rows = DefaultAppChoice.of(registry, emptyMap()).associateBy { it.kind }
        assertEquals(DefaultAppKind.entries.toSet(), rows.keys)

        val navigation = rows.getValue(DefaultAppKind.NAVIGATION)
        assertEquals("core.navigation/nav_app", navigation.key)
        assertEquals("waze", navigation.defaultId)
        assertTrue(navigation.canAsk)
        assertEquals(Current.App("וויז"), navigation.current)
        assertEquals(listOf("וויז", "גוגל מפות", "אורגניק מאפס", "אוסמאנד"), navigation.options.map { it.label })

        val messages = rows.getValue(DefaultAppKind.MESSAGES)
        assertEquals("core.messages/msg_app", messages.key)
        assertEquals(Current.App("הודעה"), messages.current)

        // The assistant's own calendar, with no question: "לשאול" is not offered.
        val calendar = rows.getValue(DefaultAppKind.CALENDAR)
        assertEquals("core.calendar/cal_app", calendar.key)
        assertEquals(Current.App("יומן העוזר"), calendar.current)
        assertFalse(calendar.canAsk)
        assertEquals("core.music/music_player", rows.getValue(DefaultAppKind.MUSIC).key)

        val timer = rows.getValue(DefaultAppKind.TIMER)
        assertEquals("core.time.alarms/clock_app", timer.key)
        assertEquals(Current.App("העוזר"), timer.current)
        assertEquals(listOf("העוזר", "אפליקציית השעון"), timer.options.map { it.label })
    }

    @Test
    fun `the kept answer is what the row says, and one a pack update dropped is the default again`() {
        val kept = mapOf(
            "core.navigation/nav_app" to "gmaps",
            "core.messages/msg_app" to ChoiceStore.ASK,
            "core.calendar/cal_app" to "com.example.gone",
        )
        val rows = DefaultAppChoice.of(registry, kept).associateBy { it.kind }
        assertEquals(Current.App("גוגל מפות"), rows.getValue(DefaultAppKind.NAVIGATION).current)
        assertEquals(Current.Asks, rows.getValue(DefaultAppKind.MESSAGES).current)
        assertEquals(Current.App("יומן העוזר"), rows.getValue(DefaultAppKind.CALENDAR).current)
    }
}
