package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import org.junit.Assert.assertEquals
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
}
