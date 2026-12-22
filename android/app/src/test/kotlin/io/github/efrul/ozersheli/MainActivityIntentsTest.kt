package io.github.efrul.ozersheli

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.ChipKeys
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.createIntent
import io.github.efrul.ozersheli.assist.createMenuItems
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.ui.navigation.AutomationEditRoute
import io.github.efrul.ozersheli.ui.navigation.CalendarRoute
import io.github.efrul.ozersheli.ui.navigation.EventRoute
import io.github.efrul.ozersheli.ui.navigation.HistoryRoute
import io.github.efrul.ozersheli.ui.navigation.ListsRoute
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.NotesRoute
import io.github.efrul.ozersheli.ui.navigation.PacksRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.ui.navigation.SettingsRoute
import io.github.efrul.ozersheli.ui.navigation.StopwatchRoute
import io.github.efrul.ozersheli.ui.navigation.UpdatesRoute
import io.github.efrul.ozersheli.ui.navigation.ZmanimRoute
import io.github.efrul.ozersheli.ui.skills.SkillsRoute
import io.github.efrul.ozersheli.widgets.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Intents that open the app on a screen: "open with" and "share" (docs/platform/updates.md §8), update notifications. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class MainActivityIntentsTest {
    private val file = Uri.parse("content://com.example.files/document/42")

    @Test
    fun `a file opened with the app or shared to it goes to the import review`() {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(file, "application/octet-stream")
        assertEquals(file, MainActivity.importUriFor(view))
        assertEquals(PacksRoute, MainActivity.routeFor(view))

        val share = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, file)
        assertEquals(file, MainActivity.importUriFor(share))
        assertEquals(PacksRoute, MainActivity.routeFor(share))

        val clip = Intent(Intent.ACTION_SEND).setType("application/zip").apply {
            clipData = ClipData.newRawUri("", file)
        }
        assertEquals("only in the clip data", file, MainActivity.importUriFor(clip))

        // Another app's file:// path cannot be read; text and links are not files.
        assertNull(MainActivity.importUriFor(Intent(Intent.ACTION_VIEW, Uri.parse("file:///sdcard/a.ozpack"))))
        assertNull(MainActivity.routeFor(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/a.ozpack"))))
        assertNull(MainActivity.importUriFor(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "שלום")))
        assertNull(MainActivity.importUriFor(Intent(Intent.ACTION_MAIN)))
        assertNull(MainActivity.importUriFor(null))
    }

    @Test
    fun `the app is offered for zip and binary files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (type in listOf("application/zip", "application/octet-stream")) {
            val intents = listOf(
                Intent(Intent.ACTION_VIEW).setDataAndType(file, type),
                Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, file),
            )
            for (intent in intents) {
                val activities = context.packageManager.queryIntentActivities(intent, 0).map { it.activityInfo.name }
                assertTrue("${intent.action} $type", MainActivity::class.java.name in activities)
            }
        }
    }

    @Test
    fun `the skills tool opens the skills screen`() {
        assertEquals(SkillsRoute, MainActivity.routeFor(Intent(MainActivity.ACTION_OPEN_SKILLS)))
    }

    /**
     * "תפתחו את היומן", "את הפתקים" and the like (docs/design/screens.md §2): the packs open the app's own screens by an
     * action, which has to be in the manifest for Android to find it, and to lead to the screen that was asked for.
     */
    @Test
    fun `every screen that the packs open is found, and is the one that was asked for`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val registry = EngineFactory(app.assets, AppGraph(app, databaseFactory = OzerDatabase::inMemory).packStore)
            .loadRegistry().registry
        val assistant = registry.packs.map { it.pack }.single { it.id == "core.assistant" }
        val screens = assistant.lists.getValue("screen").map { it.id }
        val routes = mapOf(
            "reminders" to RemindersRoute(),
            "notes" to NotesRoute,
            "lists" to ListsRoute(),
            "stopwatch" to StopwatchRoute(),
            "timers" to StopwatchRoute(tab = 1),
            "history" to HistoryRoute,
            "settings" to SettingsRoute,
        )
        assertEquals(routes.keys, screens.toSet())
        for ((screen, route) in routes + mapOf("calendar" to CalendarRoute(), "zmanim" to ZmanimRoute())) {
            val action = "io.github.efrul.ozersheli.action.OPEN_${screen.uppercase()}"
            val intent = Intent(action).setPackage(app.packageName)
            val found = app.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            assertEquals(screen, MainActivity::class.java.name, found?.activityInfo?.name)
            assertEquals(screen, route, MainActivity.routeFor(intent))
        }
        val friday = Intent(MainActivity.ACTION_OPEN_ZMANIM).putExtra(WidgetIntents.EXTRA_DATE, "2026-12-25")
        assertEquals(ZmanimRoute("2026-12-25"), MainActivity.routeFor(friday))
    }

    /** The "+" menu of the assistant's bar (docs/design/screens.md §2): each item opens the screen where it is made. */
    @Test
    fun `every item of the create menu opens the screen where it is made`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val routes = createMenuItems(context).associate { it.label to MainActivity.routeFor(createIntent(context, it)) }
        val expected = mapOf(
            "אוטומציה" to AutomationEditRoute(),
            "רשימה" to ListsRoute(create = true),
            "אירוע ביומן" to EventRoute(),
            "תזכורת" to RemindersRoute(create = true),
            "פתק" to NoteRoute(),
        )
        assertEquals(expected, routes)
        assertNull("any other chip is not one", createIntent(context, ChipItem("אחר…", key = ChipKeys.OTHER)))
    }

    @Test
    fun `update notifications open the updates screen`() {
        assertEquals(UpdatesRoute(), MainActivity.routeFor(Intent(MainActivity.ACTION_OPEN_UPDATES)))
        assertEquals(UpdatesRoute(install = true), MainActivity.routeFor(Intent(MainActivity.ACTION_INSTALL_UPDATE)))
    }

    @Test
    fun `the month widget opens the calendar on a day, or a new event on it, and nothing else`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val day = LocalDate.of(2026, 12, 24)

        assertEquals(CalendarRoute("2026-12-24"), MainActivity.routeFor(WidgetIntents.openCalendar(context, day)))
        assertEquals(
            EventRoute(date = "2026-12-24"),
            MainActivity.routeFor(WidgetIntents.openCalendar(context, day, create = true)),
        )
        // A date that is not one opens the calendar on today, as the app's own action does.
        val wrong = Intent(MainActivity.ACTION_OPEN_CALENDAR).putExtra(WidgetIntents.EXTRA_DATE, "מחר")
        assertEquals(CalendarRoute(), MainActivity.routeFor(wrong))
        // The intent resolves to the app, as a widget's must.
        assertEquals(context.packageName, WidgetIntents.openCalendar(context, day).component?.packageName)
    }
}
