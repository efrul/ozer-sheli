package io.github.efrul.ozersheli.surfaces

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import android.util.Xml
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.AssistActivity
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.widgets.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** Shortcuts to the assistant: in other apps' lists, and in a long press on the app's icon (the use review, U11). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class AssistantShortcutsTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun theAssistantIsInOtherAppsListsOfShortcuts() {
        val lists = app.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_CREATE_SHORTCUT),
            PackageManager.MATCH_DEFAULT_ONLY,
        ).map { it.activityInfo }
        val ours = lists.single { it.packageName == app.packageName }
        assertEquals(AssistantShortcutActivity::class.java.name, ours.name)
        assertTrue("other apps may open it", ours.exported)
        assertEquals("עוזר שלי", ours.loadLabel(app.packageManager).toString())
    }

    @Test
    fun aShortcutOpensTheAssistantTheWayThatWasPicked() {
        val modes = mapOf(
            AssistantShortcut.LISTEN to ("listen" to "דיבור לעוזר"),
            AssistantShortcut.TYPE to ("type" to "הקלדה לעוזר"),
            AssistantShortcut.CREATE to ("create" to "יצירה בעוזר"),
        )
        for ((shortcut, expected) in modes) {
            val (mode, name) = expected
            val result = shortcut.result(app)
            assertEquals(name, result.getStringExtra(Intent.EXTRA_SHORTCUT_NAME))
            val opens = checkNotNull(result.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java))
            assertEquals(WidgetIntents.ACTION_OPEN_ASSISTANT, opens.action)
            assertEquals(mode, opens.getStringExtra(WidgetIntents.EXTRA_MODE))
            assertOpensTheAssistant(opens)
        }
    }

    @Test
    fun theDialogOffersTheThreeWays() {
        val picked = mutableListOf<AssistantShortcut>()
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                AssistantShortcutDialog(onPick = { picked += it }, onDismiss = {})
            }
        }
        listOf("דיבור", "הקלדה", "תפריט היצירה").forEach { compose.onNodeWithText(it).performClick() }
        assertEquals(AssistantShortcut.entries, picked)
    }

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
