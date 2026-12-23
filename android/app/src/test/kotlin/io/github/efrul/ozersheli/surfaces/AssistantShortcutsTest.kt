package io.github.efrul.ozersheli.surfaces

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import android.util.Xml
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.AssistActivity
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.widgets.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** The shortcuts of a long press on the app's icon (the use review, U11). Those of other apps' lists: `PhoneIconTest`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class AssistantShortcutsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun theAppsIconHasShortcutsToSpeakTypeAndCreate() {
        val launcher = app.packageManager.getActivityInfo(
            checkNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)?.component),
            PackageManager.GET_META_DATA,
        )
        assertEquals(R.xml.shortcuts, launcher.metaData.getInt("android.app.shortcuts"))

        val shortcuts = launcherShortcuts()
        assertEquals(listOf("listen", "type", "note", "reminder"), shortcuts.keys.toList())
        for (mode in listOf("listen", "type")) {
            val opens = shortcuts.getValue(mode)
            assertEquals(WidgetIntents.ACTION_OPEN_ASSISTANT, opens.action)
            assertEquals(mode, opens.getStringExtra(WidgetIntents.EXTRA_MODE))
            assertOpensTheAssistant(opens)
        }
        assertEquals(NoteRoute(), MainActivity.routeFor(shortcuts.getValue("note")))
        assertEquals(RemindersRoute(create = true), MainActivity.routeFor(shortcuts.getValue("reminder")))
        for (id in listOf("note", "reminder")) {
            assertEquals(MainActivity::class.java.name, shortcuts.getValue(id).component?.className)
        }
    }

    /** The assistant's activity, by its name, and open to the apps that start the shortcut on their own. */
    private fun assertOpensTheAssistant(intent: Intent) {
        val component = checkNotNull(intent.component)
        assertEquals(app.packageName, component.packageName)
        assertEquals(AssistActivity::class.java.name, component.className)
        assertTrue(app.packageManager.getActivityInfo(component, 0).exported)
    }

    /** The intents of `xml/shortcuts.xml` by the shortcut's id, read as Android reads them. */
    private fun launcherShortcuts(): Map<String, Intent> = buildMap {
        val parser: XmlResourceParser = app.resources.getXml(R.xml.shortcuts)
        var id = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "shortcut" -> id = parser.getAttributeValue(ANDROID, "shortcutId")
                "intent" -> put(id, Intent.parseIntent(app.resources, parser, Xml.asAttributeSet(parser)))
            }
        }
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
