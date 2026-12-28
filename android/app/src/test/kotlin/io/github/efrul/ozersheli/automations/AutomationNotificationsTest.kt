package io.github.efrul.ozersheli.automations

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.executors.ContactsFind
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/** What the notification after an automation's run says. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationNotificationsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val notifications = AutomationNotifications(app)
    private val friday = SavedAutomation(
        id = "a1",
        title = "כל יום שישי ב-12:00: הודעה: נועם, שבת שלום",
        plan = "{}",
        createdAt = 0,
        updatedAt = 0,
    )

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AutomationNotifications.createChannel(app)
    }

    private fun text(error: String): String? {
        val say = "לא מצאתי את נועם באנשי הקשר."
        notifications.ran(friday, AutomationRun("a1", Instant.EPOCH, FireOutcome.FAILED, say = say, error = error))
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        return shown.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    }

    @Test
    fun `a failed run says the clearer reason when there is one, or else what the step said`() {
        assertEquals("${app.getString(R.string.fail_which_contact)}\n${friday.title}", text(ContactsFind.WHICH))
        assertEquals("לא מצאתי את נועם באנשי הקשר.\n${friday.title}", text("something else"))
    }
}
