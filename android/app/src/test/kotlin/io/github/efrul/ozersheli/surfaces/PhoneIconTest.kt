package io.github.efrul.ozersheli.surfaces

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.assist.AssistActivity
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.icons.OwnIcon
import io.github.efrul.ozersheli.ui.navigation.AutomationsRoute
import io.github.efrul.ozersheli.ui.navigation.CalendarRoute
import io.github.efrul.ozersheli.ui.navigation.EventRoute
import io.github.efrul.ozersheli.ui.navigation.HistoryRoute
import io.github.efrul.ozersheli.ui.navigation.ListRoute
import io.github.efrul.ozersheli.ui.navigation.ListsRoute
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.NotesRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.ui.navigation.StopwatchRoute
import io.github.efrul.ozersheli.ui.navigation.ZmanimRoute
import io.github.efrul.ozersheli.ui.skills.SkillsRoute
import io.github.efrul.ozersheli.widgets.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The 1×1 icons of what the app does: in the launcher's list, and what each opens (docs/platform/assistant.md §6.2). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class PhoneIconTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()

    /** What of the app is in other apps' lists of shortcuts, and in the launcher's own beside the widgets. */
    private val listed: List<ActivityInfo> = app.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_CREATE_SHORTCUT),
        PackageManager.MATCH_DEFAULT_ONLY,
    ).map { it.activityInfo }.filter { it.packageName == app.packageName }

    @Test
    fun `the launcher's list has the app and an icon for each thing it does, with its own name and picture`() {
        val whole = listed.single { it.name == AssistantShortcutActivity::class.java.name }
        assertEquals("עוזר שלי", whole.loadLabel(app.packageManager).toString())
        assertTrue("other apps may open it", listed.all { it.exported })

        // What the phone's own quick settings have is offered only in the app, so that the list stays short.
        val inTheAppOnly = PhoneIcon.entries.filter { icon -> listed.none { it.name == icon.alias } }
        assertEquals(listOf("MEDIA", "WIFI", "BLUETOOTH", "AIRPLANE", "BATTERY"), inTheAppOnly.map { it.name })
        for (item in listed - whole) {
            val icon = checkNotNull(PhoneIcon.ofAlias(item.name)) { "${item.name} is no icon" }
            assertEquals(item.name, icon.icon.icon, item.iconResource)
            assertEquals(app.getString(icon.label), item.loadLabel(app.packageManager).toString())
            assertEquals(AssistantShortcutActivity::class.java.name, item.targetActivity)
        }
        assertNull(PhoneIcon.ofAlias(whole.name))
    }

    @Test
    fun `an icon from the list is given at once, without a question`() {
        val alias = ComponentName(app, PhoneIcon.ZMANIM.alias)
        val activity = Robolectric.buildActivity(
            AssistantShortcutActivity::class.java,
            Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(alias),
        ).create().get()
        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
        val given = shadowOf(activity).resultIntent
        assertEquals("זמני היום", given.getStringExtra(Intent.EXTRA_SHORTCUT_NAME))
        assertNotNull(given.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java))
    }

    @Test
    fun `each icon opens what it names`() {
        val screens = mapOf(
            PhoneIcon.SKILLS to SkillsRoute,
            PhoneIcon.NOTES to NotesRoute,
            PhoneIcon.NOTE to NoteRoute(),
            PhoneIcon.LISTS to ListsRoute(),
            PhoneIcon.SHOPPING to ListRoute(ListRoute.SHOPPING, focusAdd = true),
            PhoneIcon.CALENDAR to CalendarRoute(),
            PhoneIcon.EVENT to EventRoute(),
            PhoneIcon.ZMANIM to ZmanimRoute(),
            PhoneIcon.REMINDERS to RemindersRoute(),
            PhoneIcon.REMINDER to RemindersRoute(create = true),
            PhoneIcon.TIMER to StopwatchRoute(tab = 1),
            PhoneIcon.STOPWATCH to StopwatchRoute(),
            PhoneIcon.AUTOMATIONS to AutomationsRoute,
            PhoneIcon.HISTORY to HistoryRoute,
        )
        val modes = mapOf(PhoneIcon.LISTEN to "listen", PhoneIcon.TYPE to "type", PhoneIcon.CREATE to "create")
        for (icon in PhoneIcon.entries) {
            val shortcut = icon.shortcut(app)
            assertEquals(app.getString(icon.label), shortcut.shortLabel)
            val opens = shortcut.intent
            val component = checkNotNull(opens.component) { "$icon opens no activity of ours" }
            // An app that keeps the intent starts it on its own.
            assertTrue("$icon", app.packageManager.getActivityInfo(component, 0).exported)
            when (icon) {
                in screens -> {
                    assertEquals(MainActivity::class.java.name, component.className)
                    // With an extra in it, or Android shows the app as it was left before the screen that is asked for.
                    assertTrue("$icon", opens.getBooleanExtra(WidgetIntents.EXTRA_ASKED, false))
                    assertEquals("$icon", screens[icon], MainActivity.routeFor(opens))
                }

                in modes -> {
                    assertEquals(AssistActivity::class.java.name, component.className)
                    assertEquals(modes[icon], opens.getStringExtra(WidgetIntents.EXTRA_MODE))
                }

                else -> {
                    assertEquals(AssistActivity::class.java.name, component.className)
                    assertEquals("$icon", WidgetIntents.MODE_ACTION, opens.getStringExtra(WidgetIntents.EXTRA_MODE))
                    val action = opens.getStringExtra(WidgetIntents.EXTRA_ACTION_ID)
                    assertNotNull("$icon runs $action", action?.let(ActionCatalog::find))
                }
            }
        }
        assertEquals(
            "ids that stay",
            PhoneIcon.entries.size,
            PhoneIcon.entries.map {
                it.shortcut(app).id
            }.toSet().size,
        )
    }

    /** A pinned shortcut finds its picture by the resource's name, also after an update. */
    @Test
    fun `the resource of each icon is named after it`() {
        for (icon in ShortcutIcon.entries) {
            assertEquals("ic_shortcut_${icon.id}", app.resources.getResourceEntryName(icon.icon))
            assertEquals("ic_shortcut_${icon.id}_foreground", app.resources.getResourceEntryName(icon.picture))
            assertEquals("icon_${icon.id}", app.resources.getResourceEntryName(icon.label))
        }
        for (action in ActionCatalog.all) assertNotNull(action.icon, ShortcutIcon.byName(action.icon))
        val drawn = ActionCatalog.all.map { ShortcutIcon.byName(it.icon) }
        assertEquals("each action of the app has an icon of its own", drawn.size, drawn.toSet().size)
    }

    @Test
    fun `the app in the list asks which icon, and offers what the user made`() {
        val home = OwnIcon.OfAction(
            Action("my:1", "לנווט הביתה", "home", ActionDoes.Say("תנווט הביתה")),
            ShortcutIcon.HOME,
        )
        val picked = mutableListOf<Any>()
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                PhoneIconChoice(own = listOf(home), onIcon = { picked += it }, onOwn = { picked += it }, onDismiss = {})
            }
        }
        compose.onNodeWithText("איזה אייקון להוסיף?").assertExists()
        compose.onNodeWithText("פתק חדש").performClick()
        compose.onNodeWithText("לנווט הביתה").performScrollTo().performClick()
        assertEquals(listOf(PhoneIcon.NOTE, home), picked)
    }

    @Test
    fun `a name says which icon fits`() {
        assertEquals(ShortcutIcon.MOON, IconGuess.of("לילה טוב"))
        assertEquals(ShortcutIcon.HOME, IconGuess.of("לנווט הביתה"))
        assertEquals(ShortcutIcon.CANDLE, IconGuess.of("מצב שבת"))
        assertEquals(ShortcutIcon.LAUNDRY, IconGuess.of("להוציא את הכביסה"))
        assertEquals(ShortcutIcon.MEDICINE, IconGuess.of("תרופות בערב"))
        assertNull(IconGuess.of("משהו אחר"))
        // Saved before there was a choice: "lightbulb" for any request, so the name says more.
        val request = Action("my:1", "להתקשר לאמא", "lightbulb", ActionDoes.Say("תתקשר לאמא"))
        assertEquals(ShortcutIcon.CALL, IconGuess.of(request))
        assertEquals(ShortcutIcon.IDEAS, IconGuess.of(request.copy(label = "משהו אחר")))
        assertEquals("what was chosen stays", ShortcutIcon.STAR, IconGuess.of(request.copy(icon = "star")))
    }
}
