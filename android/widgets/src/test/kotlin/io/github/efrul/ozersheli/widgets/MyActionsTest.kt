package io.github.efrul.ozersheli.widgets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.widgets.actions.MyActionsWidget
import io.github.efrul.ozersheli.widgets.actions.actionTiles
import io.github.efrul.ozersheli.widgets.listen.Listening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What "הפעולות שלי" shows for the chosen actions, and which taps switch in place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MyActionsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun theChosenActionsInTheirOrder() {
        val tiles = actionTiles(listOf("note", "torch", "agenda"), ActionCatalog.all, emptyMap(), context)

        assertEquals(listOf("note", "torch", "agenda"), tiles.map { it.id })
        assertEquals(listOf("פתק", "פנס", "סדר היום"), tiles.map { it.label })
    }

    @Test
    fun noneChosenShowsTheDefaults() {
        val tiles = actionTiles(emptyList(), ActionCatalog.all, emptyMap(), context)

        assertEquals(MyActionsWidget.DEFAULT_ACTIONS, tiles.map { it.id })
    }

    @Test
    fun anActionThatIsGoneIsLeftOutAndOnlyGoneOnesMeanTheDefaults() {
        assertEquals(
            listOf("torch"),
            actionTiles(listOf("personal.3", "torch"), ActionCatalog.all, emptyMap(), context).map { it.id },
        )
        assertEquals(
            MyActionsWidget.DEFAULT_ACTIONS,
            actionTiles(listOf("personal.3"), ActionCatalog.all, emptyMap(), context).map { it.id },
        )
    }

    @Test
    fun aPersonalActionOfferedByTheAppIsShown() {
        val mine = Action("personal.7", "בוקר טוב", "sun", ActionDoes.Say("בוקר טוב"))

        val tiles = actionTiles(listOf("personal.7"), ActionCatalog.all + mine, emptyMap(), context)

        assertEquals(listOf("בוקר טוב"), tiles.map { it.label })
        assertFalse(tiles.single().inPlace)
    }

    @Test
    fun aSwitchSaysItsStateInAWordAndSwitchesInPlace() {
        val states = mapOf(Switch.TORCH to SwitchState(on = true), Switch.BLUETOOTH to SwitchState(on = false))

        val (torch, bluetooth, note) = actionTiles(
            listOf("torch", "bluetooth", "note"),
            ActionCatalog.all,
            states,
            context,
        )

        assertEquals("דולק", torch.state)
        assertTrue(torch.on)
        assertTrue(torch.inPlace)
        assertEquals("כבוי", bluetooth.state)
        assertFalse(bluetooth.on)
        assertTrue(bluetooth.inPlace)
        assertNull(note.state)
        assertFalse(note.inPlace)
    }

    @Test
    fun aSwitchThatOnlyOpensItsSettingsOrIsUnknownOpensTheAssistant() {
        val states = mapOf(Switch.WIFI to SwitchState(on = true, opensSettings = true))

        val (wifi, torch) = actionTiles(listOf("wifi", "torch"), ActionCatalog.all, states, context)

        assertEquals("דולק", wifi.state)
        assertFalse(wifi.inPlace)
        assertEquals("וויפי. דולק. פותח הגדרות", wifi.description)
        // No flash, or not read yet: nothing is said of its state, and the assistant answers.
        assertNull(torch.state)
        assertFalse(torch.inPlace)
    }

    @Test
    fun atMostEight() {
        val all = ActionCatalog.all.map { it.id }

        assertEquals(MyActionsWidget.MAX_ACTIONS, actionTiles(all, ActionCatalog.all, emptyMap(), context).size)
    }

    @Test
    fun theWidgetsThatListenRunTheCatalogsActionsForTheirTools() {
        val tools = Listening.entries.associate { listening ->
            val does = ActionCatalog.find(listening.actionId)?.does
            listening to (does as ActionDoes.Listen).toolId
        }

        assertEquals(
            mapOf(Listening.DICTATE to "notes.create", Listening.DIAL to "phone.call", Listening.SONG to "music.play"),
            tools,
        )
        // Only the id goes in the intent: the app finds the tool by it.
        assertEquals("song", Listening.SONG.intent(context).getStringExtra(WidgetIntents.EXTRA_ACTION_ID))
    }
}
