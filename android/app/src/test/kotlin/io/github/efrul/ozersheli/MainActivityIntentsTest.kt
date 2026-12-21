package io.github.efrul.ozersheli

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.ui.navigation.CalendarRoute
import io.github.efrul.ozersheli.ui.navigation.EventRoute
import io.github.efrul.ozersheli.ui.navigation.SettingsRoute
import io.github.efrul.ozersheli.ui.navigation.UpdatesRoute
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
        assertEquals(SettingsRoute, MainActivity.routeFor(view))

        val share = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, file)
        assertEquals(file, MainActivity.importUriFor(share))
        assertEquals(SettingsRoute, MainActivity.routeFor(share))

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
