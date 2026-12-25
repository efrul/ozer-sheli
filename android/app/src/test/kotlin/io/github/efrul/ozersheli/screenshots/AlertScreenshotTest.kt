package io.github.efrul.ozersheli.screenshots

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.alerts.Alert
import io.github.efrul.ozersheli.alerts.AlertButton
import io.github.efrul.ozersheli.alerts.AlertKind
import io.github.efrul.ozersheli.alerts.AlertScreen
import io.github.efrul.ozersheli.data.model.AlertStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The screen of an alert that comes over the whole phone (docs/design/screens.md §5), on the mini phone. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class AlertScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        ApplicationProvider.getApplicationContext<Application>(),
        name.hashCode(),
        Intent(name),
        PendingIntent.FLAG_IMMUTABLE,
    )

    @Test
    fun reminder() = show(
        "alert_reminder",
        Alert(
            key = "reminder-1",
            kind = AlertKind.REMINDER,
            title = "להתקשר לסבתא",
            text = "היום ב-17:30",
            style = AlertStyle.FULL,
            open = action("open"),
            buttons = listOf("בוצע", "עוד 10 דקות", "בעוד שעה").map { AlertButton(it, action(it)) },
        ),
    )

    @Test
    fun event() = show(
        "alert_event",
        Alert(
            key = "event-1",
            kind = AlertKind.EVENT,
            title = "אסיפת הורים של כיתה ג׳, עם המחנכת ועם היועצת",
            text = "היום ב-19:00 · בית הספר",
            style = AlertStyle.FULL,
            open = action("open"),
            buttons = listOf("סגירה", "עוד 10 דקות").map { AlertButton(it, action(it)) },
        ),
    )

    /** A timer with a name says what it is above it; one without is called "טיימר", once. */
    @Test
    fun timer() {
        var title by mutableStateOf("פסטה: הזמן נגמר")
        val buttons = listOf("עצירה", "עוד דקה").map { AlertButton(it, action(it)) }
        compose.setThemed {
            AlertScreen(
                Alert("timer-1", AlertKind.TIMER, title, "10 דקות", AlertStyle.FULL, action("open"), buttons),
                onButton = {},
                onOpen = {},
            )
        }
        compose.onNodeWithText("טיימר").assertIsDisplayed()
        title = "טיימר: הזמן נגמר"
        compose.onNodeWithText("טיימר").assertDoesNotExist()
        compose.captureRoot("alert_timer")
    }

    private fun show(name: String, alert: Alert) {
        val pressed = mutableListOf<String>()
        compose.setThemed { AlertScreen(alert, onButton = { pressed += it.label }, onOpen = { pressed += "open" }) }
        compose.captureRoot(name)
        alert.buttons.forEach { compose.onNodeWithText(it.label).performClick() }
        compose.onNodeWithText("פתיחה באפליקציה").performClick()
        assertEquals(alert.buttons.map { it.label } + "open", pressed)
    }
}
