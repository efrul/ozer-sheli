package io.github.efrul.ozersheli.ui.settings

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.ui.settings.DefaultAppChoice.Current
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * "ברירות מחדל" (U28), from the packs the APK carries: a row for each kind, with the keys the engine keeps answers in,
 * and in each only what is installed on the phone.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class DefaultAppsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, databaseFactory = OzerDatabase::inMemory)
    private val registry = graph.engineFactory.loadRegistry().registry

    /** Installs [name], whose one screen opens from the launcher and takes [filters]. */
    private fun install(name: String, label: String, vararg filters: IntentFilter) {
        val shadow = shadowOf(app.packageManager)
        val info = ApplicationInfo().apply {
            packageName = name
            nonLocalizedLabel = label
            flags = ApplicationInfo.FLAG_INSTALLED
        }
        shadow.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = info
            },
        )
        val screen = ComponentName(name, "$name.Main")
        shadow.addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = name
                this.name = screen.className
                applicationInfo = info
                nonLocalizedLabel = label
            },
        )
        val launcher = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        (filters.toList() + launcher).forEach { shadow.addIntentFilterForActivity(screen, it) }
    }

    private fun takes(action: String, scheme: String? = null, type: String? = null) = IntentFilter(action).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        scheme?.let(::addDataScheme)
        type?.let(::addDataType)
    }

    private fun maps(name: String, label: String, scheme: String = "geo") =
        install(name, label, takes(Intent.ACTION_VIEW, "geo"), takes(Intent.ACTION_VIEW, scheme))

    private fun rows(kept: Map<String, String> = emptyMap()) = runBlocking {
        val names = graph.appIndex.all(refresh = true).associate { it.packageName to it.label }
        val others = DefaultAppKind.entries.associateWith { kind ->
            kind.opens?.let { graph.appIndex.taking(it()) }.orEmpty().map { DefaultAppOption(it.packageName, it.label) }
        }
        DefaultAppChoice.of(registry, kept, graph.availability(), others, names::get).associateBy { it.kind }
    }

    @Test
    fun `a row for each kind, keyed as the engine keeps the answer, with what is on the phone`() {
        maps("com.waze", "Waze", "https")
        maps("com.google.android.apps.maps", "מפות", "google.navigation")
        maps("ari.moovidos.com", "מובידוס", "moovidos")
        maps("il.co.amudanan", "עמוד ענן")
        install("com.android.deskclock", "שעון", takes(AlarmClock.ACTION_SET_TIMER))
        val rows = rows()
        assertEquals(DefaultAppKind.entries.toSet(), rows.keys)

        // The pack's apps that are installed, by the names the phone gives them, and then a maps app it does not know.
        val navigation = rows.getValue(DefaultAppKind.NAVIGATION)
        assertEquals("core.navigation/nav_app", navigation.key)
        assertEquals(listOf("Waze", "מפות", "מובידוס", "עמוד ענן"), navigation.options.map { it.label })
        assertEquals(listOf("waze", "gmaps", "moovidos", "il.co.amudanan"), navigation.options.map { it.id })
        assertEquals("waze", navigation.defaultId)
        assertTrue(navigation.canAsk)
        assertEquals(Current.App("Waze"), navigation.current)

        val messages = rows.getValue(DefaultAppKind.MESSAGES)
        assertEquals("core.messages/msg_app", messages.key)
        assertEquals(Current.App("הודעה"), messages.current)
        assertEquals("without WhatsApp there is nothing to ask", listOf("sms"), messages.options.map { it.id })
        assertFalse(messages.canAsk)

        // The assistant's own calendar, with no question: "לשאול" is not offered.
        val calendar = rows.getValue(DefaultAppKind.CALENDAR)
        assertEquals("core.calendar/cal_app", calendar.key)
        assertEquals(Current.App("יומן העוזר"), calendar.current)
        assertEquals(listOf("own"), calendar.options.map { it.id })
        assertFalse(calendar.canAsk)

        val timer = rows.getValue(DefaultAppKind.TIMER)
        assertEquals("core.time.alarms/clock_app", timer.key)
        assertEquals(Current.App("העוזר"), timer.current)
        assertEquals(listOf("העוזר", "אפליקציית השעון"), timer.options.map { it.label })
    }

    @Test
    fun `without the pack's default, the first app that is here opens`() {
        maps("ari.moovidos.com", "מובידוס", "moovidos")
        val navigation = rows().getValue(DefaultAppKind.NAVIGATION)
        assertEquals("moovidos", navigation.defaultId)
        assertEquals(Current.App("מובידוס"), navigation.current)
        assertFalse(navigation.canAsk)
    }

    @Test
    fun `a phone without such an app says so, and the assistant's own are always there`() {
        val rows = rows()
        assertEquals(Current.Nothing, rows.getValue(DefaultAppKind.NAVIGATION).current)
        assertEquals("core.music/music_player", rows.getValue(DefaultAppKind.MUSIC).key)
        assertEquals(Current.Nothing, rows.getValue(DefaultAppKind.MUSIC).current)
        assertEquals(listOf("own"), rows.getValue(DefaultAppKind.TIMER).options.map { it.id })
        assertEquals(Current.App("יומן העוזר"), rows.getValue(DefaultAppKind.CALENDAR).current)
    }

    @Test
    fun `any player or calendar that takes the request can be chosen`() {
        install("com.example.player", "נגן", takes("android.media.action.MEDIA_PLAY_FROM_SEARCH"))
        install(
            "com.example.calendar",
            "לוח",
            takes(Intent.ACTION_INSERT, "content", "vnd.android.cursor.dir/event"),
        )
        val rows = rows(mapOf("core.music/music_player" to "com.example.player"))
        val music = rows.getValue(DefaultAppKind.MUSIC)
        assertEquals(listOf(DefaultAppOption("com.example.player", "נגן")), music.options)
        assertEquals(Current.App("נגן"), music.current)
        assertEquals(Current.Android, rows().getValue(DefaultAppKind.MUSIC).current)
        assertEquals(
            listOf("own", "phone", "com.example.calendar"),
            rows.getValue(DefaultAppKind.CALENDAR).options.map { it.id },
        )
    }

    @Test
    fun `the kept answer is what the row says, and an app that is gone is the default again`() {
        maps("com.waze", "Waze", "https")
        maps("com.google.android.apps.maps", "מפות", "google.navigation")
        install("com.whatsapp", "WhatsApp", takes(Intent.ACTION_VIEW, "https"))
        val rows = rows(
            mapOf(
                "core.navigation/nav_app" to "gmaps",
                "core.messages/msg_app" to ChoiceStore.ASK,
                "core.calendar/cal_app" to "com.example.gone",
            ),
        )
        assertEquals(Current.App("מפות"), rows.getValue(DefaultAppKind.NAVIGATION).current)
        assertEquals(Current.Asks, rows.getValue(DefaultAppKind.MESSAGES).current)
        assertEquals(Current.App("יומן העוזר"), rows.getValue(DefaultAppKind.CALENDAR).current)
        val gone = rows(mapOf("core.navigation/nav_app" to "organic")).getValue(DefaultAppKind.NAVIGATION)
        assertEquals(Current.App("Waze"), gone.current)
    }
}
