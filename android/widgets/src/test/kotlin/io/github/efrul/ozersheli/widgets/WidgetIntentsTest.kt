package io.github.efrul.ozersheli.widgets

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.model.FormerLists
import io.github.efrul.ozersheli.widgets.config.WidgetContact
import io.github.efrul.ozersheli.widgets.listen.callIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The intents that widgets put behind their buttons. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetIntentsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun anActionOfMyActionsIsSentByItsIdOnly() {
        val intent = WidgetIntents.runAction(context, "torch")

        assertEquals(WidgetIntents.ACTION_OPEN_ASSISTANT, intent.action)
        assertEquals(WidgetIntents.MODE_ACTION, intent.getStringExtra(WidgetIntents.EXTRA_MODE))
        assertEquals("torch", intent.getStringExtra(WidgetIntents.EXTRA_ACTION_ID))
        assertEquals(
            setOf(WidgetIntents.EXTRA_MODE, WidgetIntents.EXTRA_ACTION_ID, WidgetIntents.EXTRA_SOURCE),
            intent.extras?.keySet(),
        )
    }

    /** From the trial of 2026-12-27: the zmanim opened from their widget through the assistant's window, which was seen. */
    @Test
    fun anActionThatOpensAScreenDoesNotGoThroughTheAssistant() {
        ActionCatalog.all.forEach { action ->
            val intent = WidgetIntents.runAction(context, action)
            val screen = action.does is ActionDoes.OpenScreen
            assertEquals(action.id, !screen, intent.action == WidgetIntents.ACTION_OPEN_ASSISTANT)
            // With no extra Android shows the app as it was left first.
            if (screen) assertTrue(action.id, intent.getBooleanExtra(WidgetIntents.EXTRA_ASKED, false))
        }
        assertEquals(
            WidgetIntents.ACTION_OPEN_ZMANIM,
            WidgetIntents.openScreen(context, AppScreen.ZMANIM).action,
        )
    }

    @Test
    fun aReminderOpensByItsId() {
        val intent = WidgetIntents.openReminders(context, id = 7)
        assertEquals(WidgetIntents.ACTION_OPEN_REMINDERS, intent.action)
        assertEquals(7L, intent.getLongExtra(WidgetIntents.EXTRA_REMINDER_ID, 0))
    }

    @Test
    fun aSuggestedActionIsSentByItsIdOnly() {
        val intent = WidgetIntents.runSuggestion(context, "agenda")

        assertEquals(WidgetIntents.ACTION_OPEN_ASSISTANT, intent.action)
        assertEquals(context.packageName, intent.`package`)
        assertEquals(WidgetIntents.MODE_RUN, intent.getStringExtra(WidgetIntents.EXTRA_MODE))
        assertEquals("agenda", intent.getStringExtra(WidgetIntents.EXTRA_SUGGESTION_ID))
        // No request text: the app runs what its own ranking holds for the id.
        assertEquals(
            setOf(WidgetIntents.EXTRA_MODE, WidgetIntents.EXTRA_SUGGESTION_ID, WidgetIntents.EXTRA_SOURCE),
            intent.extras?.keySet(),
        )
    }

    @Test
    fun aChosenContactIsCalledAtOnceOnlyWithDirectCalls() {
        val mom = WidgetContact("אמא", "0501234567")

        assertEquals(Intent.ACTION_DIAL, callIntent(mom, direct = false).action)
        assertEquals("tel:0501234567", callIntent(mom, direct = false).dataString)
        assertEquals(Intent.ACTION_CALL, callIntent(mom, direct = true).action)
    }

    /** A widget or an icon from before the lists were notes holds the id that its list had then. */
    @Test
    fun aListOpensAsTheNoteThatItIs_alsoFromAnOldIntent() {
        val opens = WidgetIntents.openList(context, 12, focusAdd = true)
        assertEquals(WidgetIntents.ACTION_OPEN_LIST, opens.action)
        assertEquals(12L, WidgetIntents.listOf(opens))
        val former = Intent(WidgetIntents.ACTION_OPEN_LIST).putExtra(WidgetIntents.EXTRA_LIST_ID, 3L)
        assertEquals(FormerLists.noteId(3), WidgetIntents.listOf(former))
        val shopping = WidgetIntents.openList(context, WidgetIntents.SHOPPING_LIST)
        assertEquals(WidgetIntents.SHOPPING_LIST, WidgetIntents.listOf(shopping))
        assertEquals(0L, WidgetIntents.listOf(WidgetIntents.openList(context, listId = null)))
    }
}
