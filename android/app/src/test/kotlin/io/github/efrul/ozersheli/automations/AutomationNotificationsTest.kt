package io.github.efrul.ozersheli.automations

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.LaterSteps
import io.github.efrul.ozersheli.engine.Plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The question of an automation that asks before it runs ("לשאול קודם"), as its notification. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationNotificationsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val notifications = AutomationNotifications(context)
    private val saved = SavedAutomation(
        id = "a1",
        title = "בכל פעם שמגיעים הביתה: פנס: תדליק",
        plan = "",
        createdAt = 0,
        updatedAt = 0,
    )
    private val question =
        LaterRun(LaterRun.ask("a1"), "a1", saved.title, 0, LaterSteps(Duration.ZERO, Plan(steps = emptyList())))

    private fun ask(automation: SavedAutomation): Notification {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AutomationNotifications.createChannel(context)
        notifications.asks(question, automation, Duration.ofHours(2))
        return manager.activeNotifications.single().notification
    }

    @Test
    fun `it says what is about to run, and has a yes and a no`() {
        val shown = ask(saved)
        assertEquals("להפעיל אוטומציה?", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(saved.title, shown.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Duration.ofHours(2).toMillis(), shown.timeoutAfter)
        val (yes, no) = shown.actions
        assertEquals("הפעלה" to "לא הפעם", yes.title.toString() to no.title.toString())
        // A locked phone is opened before the yes, and not before the no.
        assertTrue(yes.isAuthenticationRequired)
        assertFalse(no.isAuthenticationRequired)
        val run = shadowOf(yes.actionIntent).savedIntent
        assertEquals(AutomationReceiver.ACTION_FIRE to "ask-a1", run.action to run.data?.lastPathSegment)
        val cancel = shadowOf(no.actionIntent).savedIntent
        assertEquals(AutomationReceiver.ACTION_CANCEL to "ask-a1", cancel.action to cancel.data?.lastPathSegment)
        assertEquals(cancel.action, shadowOf(shown.deleteIntent).savedIntent.action)

        notifications.waited(question.id)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun `one with a name is asked about by it`() {
        val shown = ask(saved.copy(name = "אור בכניסה"))
        assertEquals("להפעיל את „אור בכניסה”?", shown.extras.getString(Notification.EXTRA_TITLE))
    }
}
