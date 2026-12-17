package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultUiTest {
    @Test
    fun `a card shows its tool's icon, else its category's`() {
        // The engine fills ResultCard.icon with the category's icon (skills/categories.yaml).
        fun icon(toolId: String, category: String) = ResultCard("כרטיס", toolId = toolId, icon = category).iconRes()
        assertEquals(OzerIcons.Candle, icon("zmanim.get", "calendar_month"))
        assertEquals(OzerIcons.Alarm, icon("reminders.create", "notifications"))
        assertEquals(OzerIcons.Checklist, icon("lists.add", "checklist"))
        // An imported tool with an unknown prefix gets its category's icon, and an unknown category the sparkle.
        assertEquals(OzerIcons.Today, icon("omer.count", "calendar_month"))
        assertEquals(OzerIcons.Sparkle, icon("omer.count", "rocket"))
        assertEquals(OzerIcons.Sparkle, (null as ResultCard?).iconRes())
    }

    @Test
    fun `done and confirmation cards use the card's icon`() {
        val calc = ResultCard("מחשבון", "60", "calc.evaluate", "calculate")
        assertEquals(OzerIcons.Calculate, Response.Done("15 כפול 4 = 60", calc).toResultUi("אחר").icon)
        val call = ResultCard("התקשרות לאיש קשר", null, "phone.call", "call")
        assertEquals(OzerIcons.Call, Response.NeedsConfirmation("להתקשר?", call, "t").toResultUi("אחר").icon)
    }

    @Test
    fun `a card that closes by itself stays long enough to read`() {
        fun millis(say: String) = Response.Done(say, null).toResultUi("אחר").readingMillis()
        // A short answer keeps the old four seconds.
        assertEquals(AUTO_CLOSE_MIN_MS, millis("השעה 23:18"))
        // Found on the emulator: both opinions of a zman closed before they could be read.
        val zman = millis("סוף זמן קריאת שמע מחר לפי המג״א: 08:24, ולפי הגר״א: 09:03.")
        assertTrue("$zman", zman in 7_000L..10_000L)
        assertTrue(millis("היום 23 לעומר, שהם שלושה שבועות ושני ימים") < zman)
        // A very long answer stops at the cap, and the card's body counts too.
        assertEquals(AUTO_CLOSE_MAX_MS, millis("א".repeat(500)))
        val card = ResultCard("מחשבון", "תוצאה ארוכה ".repeat(5), "calc.evaluate", "calculate")
        assertTrue(Response.Done("60", card).toResultUi("אחר").readingMillis() > millis("60"))
    }
}
