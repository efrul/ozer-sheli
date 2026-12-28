package io.github.efrul.ozersheli

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AgendaKeys
import io.github.efrul.ozersheli.assist.ChipKeys
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.createMenuItems
import io.github.efrul.ozersheli.assist.editAutomationIntent
import io.github.efrul.ozersheli.assist.openIntent
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.platform.install
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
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
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.settings.SettingsTopicRoute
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
        // "עריכה" on "לשמור אוטומציה?", over another app.
        assertEquals(
            AutomationEditRoute(idea = "כשמחברים אוזניות תדליק את הפנס", waiting = "t"),
            MainActivity.routeFor(editAutomationIntent(app, "t", "כשמחברים אוזניות תדליק את הפנס")),
        )
        val friday = Intent(MainActivity.ACTION_OPEN_ZMANIM).putExtra(WidgetIntents.EXTRA_DATE, "2026-12-25")
        assertEquals(ZmanimRoute("2026-12-25"), MainActivity.routeFor(friday))
    }

    /** The "+" menu of the assistant's bar (docs/design/screens.md §2): each item opens the screen where it is made. */
    @Test
    fun `every item of the create menu opens the screen where it is made`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val routes = createMenuItems(context).associate { it.label to MainActivity.routeFor(openIntent(context, it)) }
        val expected = mapOf(
            "אוטומציה" to AutomationEditRoute(),
            "פקודה" to AutomationEditRoute(command = ""),
            "רשימה" to ListsRoute(create = true),
            "אירוע ביומן" to EventRoute(),
            "תזכורת" to RemindersRoute(create = true),
            "פתק" to NoteRoute(),
        )
        assertEquals(expected, routes)
        assertNull("any other chip is not one", openIntent(context, ChipItem("אחר…", key = ChipKeys.OTHER)))
    }

    /** "כשאני אומר לילה טוב…" that was not understood to its end goes on in the page of a command, with its words. */
    @Test
    fun `a command that was said opens its page with what followed the words "when I say"`() {
        val said = Intent(MainActivity.ACTION_NEW_ACTION).putExtra(MainActivity.EXTRA_TEXT, "לילה טוב תבשלו מרק ")
        assertEquals(AutomationEditRoute(command = "לילה טוב תבשלו מרק"), MainActivity.routeFor(said))
        val new = Intent(MainActivity.ACTION_NEW_ACTION)
        assertEquals(AutomationEditRoute(command = ""), MainActivity.routeFor(new))
    }

    /** What is tapped in the answer to "מה יש לי היום" (docs/design/screens.md §18) is what opens. */
    @Test
    fun `a tap on an agenda opens the thing itself`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val friday = LocalDate.of(2026, 12, 25)
        fun entry(source: EntrySource) = DayEntry("רופא", source, id = 7, beginMillis = 1_000, endMillis = 2_000)
        fun opens(key: String) = MainActivity.routeFor(openIntent(context, ChipItem("רופא", key = key)))
        assertEquals(EventRoute(id = 7), opens(AgendaKeys.entry(entry(EntrySource.OURS), friday)))
        assertEquals(RemindersRoute(id = 7), opens(AgendaKeys.entry(entry(EntrySource.REMINDER), friday)))
        assertEquals(CalendarRoute("2026-12-25"), opens(AgendaKeys.day(friday)))
        assertEquals(EventRoute(date = "2026-12-25"), opens(AgendaKeys.newEvent(friday)))
        assertEquals(RemindersRoute(create = true, date = "2026-12-25"), opens(AgendaKeys.newReminder(friday)))
        assertEquals(SettingsTopicRoute(SettingsTopic.CALENDAR.name), opens(AgendaKeys.CONNECT))

        // An event of the phone's own calendar is the calendar app's, and without one our calendar shows its day.
        val key = AgendaKeys.entry(entry(EntrySource.DEVICE), friday)
        assertEquals(CalendarRoute("2026-12-25"), opens(key))
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.install(
            "com.google.android.calendar",
            "יומן",
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("content")
                addDataAuthority("com.android.calendar", null)
            },
        )
        val phone = openIntent(context, ChipItem("רופא", key = key))
        assertNull(phone?.component)
        assertEquals("content://com.android.calendar/events/7", phone?.dataString)
        assertEquals(1_000L, phone?.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0))
        assertNull(openIntent(context, ChipItem("רופא", key = ChipKeys.OPEN + "phone:7")))
        assertNull(openIntent(context, ChipItem("רופא", key = ChipKeys.OPEN + "moon:7")))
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
