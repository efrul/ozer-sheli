package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.designsystem.component.ResultTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.PrivacyGate
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.engine.ResultRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultUiTest {
    @Test
    fun `a stop's departures are grouped by line and direction, with the next one after the first`() {
        val rows = listOf(
            ResultRow("לגילה", "לפי הלוח", "4 דק׳", badge = "71"),
            ResultRow("לרמות", "לפי הלוח", "7 דק׳", badge = "12"),
            ResultRow("לגילה", "לפי הלוח", "09:58", badge = "71"),
            ResultRow("לגילה", "לפי הלוח", "10:20", badge = "71"),
        )
        assertEquals(
            listOf(
                ResultRow("לגילה", "לפי הלוח · ואז 09:58", "4 דק׳", badge = "71"),
                ResultRow("לרמות", "לפי הלוח", "7 דק׳", badge = "12"),
            ),
            RowGroups.lines(rows) { "ואז $it" },
        )
    }

    @Test
    fun `transit answers have the forms of their sketches, by the tool that answered`() {
        assertEquals(RowsLayout.STOP, RowsLayout.of("moovidos.stop_named"))
        assertEquals(RowsLayout.TRIP, RowsLayout.of("moovidos.route_from_saved"))
        assertEquals(RowsLayout.LIST, RowsLayout.of("moovidos.nearby"))
        assertEquals(RowsLayout.LIST, RowsLayout.of("calls.day"))
        assertEquals(RowsLayout.LIST, RowsLayout.of(null))
    }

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
        // The card's body counts too.
        val card = ResultCard("מחשבון", "תוצאה ארוכה ".repeat(5), "calc.evaluate", "calculate")
        assertTrue(Response.Done("60", card).toResultUi("אחר").readingMillis() > millis("60"))
    }

    @Test
    fun `an answer that takes long to read stays until it is closed`() {
        // The use review, U5: a list of times that is scrolled must not close in the middle.
        assertTrue(Response.Done("השעה 23:18", null).toResultUi("אחר").autoClose)
        val times = (5..20).joinToString("\n") { "זמן של משהו: ${it.toString().padStart(2, '0')}:00" }
        val long = Response.Done(times, null).toResultUi("אחר")
        assertTrue(long.readingMillis() > AUTO_CLOSE_MAX_MS)
        assertEquals(false, long.autoClose)
    }

    @Test
    fun `a long answer is a title and a line for each other part`() {
        // The owner, on the good-morning card: the whole answer read as one block of text.
        val morning = Response.Done(
            "בוקר טוב! היום ח׳ בטבת תשפ״ז, פרשת ויגש. סוף זמן קריאת שמע לפי המג״א: 08:25, ולפי הגר״א: 09:04. " +
                "אין תזכורות להיום. הסוללה ב-100%.",
            null,
        ).toResultUi("אחר")
        assertEquals("בוקר טוב!", morning.title)
        assertEquals(
            listOf(
                "היום ח׳ בטבת תשפ״ז, פרשת ויגש.",
                "סוף זמן קריאת שמע לפי המג״א: 08:25, ולפי הגר״א: 09:04.",
                "אין תזכורות להיום.",
                "הסוללה ב-100%.",
            ),
            morning.lines,
        )
        // One sentence stays whole, times and quotes included; a line break also starts a line.
        assertEquals(listOf("כיוונתי תזכורת למחר ב-08:00."), AnswerParts.of("כיוונתי תזכורת למחר ב-08:00."))
        assertEquals(
            listOf("לא מצאתי אפליקציית הקלטה.", "אפשר לומר \"תפתחו את מקליט הקול\"."),
            AnswerParts.of("לא מצאתי אפליקציית הקלטה. אפשר לומר \"תפתחו את מקליט הקול\"."),
        )
        assertEquals(listOf("זמני שבת", "הדלקת נרות: 15:57"), AnswerParts.of("זמני שבת\nהדלקת נרות: 15:57"))
        val failed = Response.Failed("לא הצלחתי. אפשר לנסות שוב?", "x").toResultUi("אחר")
        assertEquals("לא הצלחתי.", failed.title)
        assertEquals(listOf("אפשר לנסות שוב?"), failed.lines)
        // The lines count for the time the card stays open.
        assertTrue(morning.readingMillis() > morning.copy(lines = emptyList()).readingMillis())
    }

    @Test
    fun `what was done can be undone, then edited or opened`() {
        fun actions(response: Response) = response.toResultUi("אחר").actions
        val card = ResultCard("תזכורת · מחר 08:00", toolId = "reminders.create", icon = "notifications")
        assertEquals(
            listOf(ResultAction.UNDO, ResultAction.EDIT),
            actions(Response.Done("כיוונתי.", card, undoable = true)),
        )
        val list = card.copy(toolId = "lists.add", actions = listOf("open"))
        assertEquals(
            listOf(ResultAction.UNDO, ResultAction.OPEN),
            actions(Response.Done("הוספתי.", list, undoable = true)),
        )
        assertEquals(emptyList<ResultAction>(), actions(Response.Done("השעה 12:00.", card.copy(toolId = "time.now"))))
        // A tool's card can be edited from its interpretation chip; an answer without a tool cannot.
        assertTrue(Response.Done("כיוונתי.", card).toResultUi("אחר").editable)
        assertEquals(false, Response.Done("שלום.", null).toResultUi("אחר").editable)
    }

    @Test
    fun `follow-ups become chips that send their request or open it in the keyboard`() {
        // The design review, D20: chips under the card for what people usually ask next (pack-format.md §5.9).
        val card = ResultCard(title = "תזכורת · מחר 08:00", body = "לקנות חלב", toolId = "reminders.create")
        val followUps = listOf(
            FollowUp("להזכיר גם בערב", "להזכיר לי מחר בערב לקנות חלב", toolId = "reminders.create"),
            FollowUp("עוד משהו לרשימה", "להוסיף לרשימת קניות", prefill = true, toolId = "lists.add"),
            FollowUp("משהו", "משהו", icon = "notifications"),
        )
        val ui = Response.Done("כיוונתי.", card, undoable = true, followUps = followUps).toResultUi("אחר")
        assertEquals(listOf("להזכיר גם בערב", "עוד משהו לרשימה", "משהו"), ui.chips.map { it.label })
        assertEquals(
            listOf(
                ChipKeys.say("להזכיר לי מחר בערב לקנות חלב"),
                // A prefill opens with a space, ready for the rest.
                ChipKeys.type("להוסיף לרשימת קניות "),
                ChipKeys.say("משהו"),
            ),
            ui.chips.map { it.key },
        )
        // The icon of the tool the request runs, else the one the engine gave.
        assertEquals(OzerIcons.byName("reminders.create"), ui.chips[0].icon)
        assertEquals(OzerIcons.byName("notifications"), ui.chips[2].icon)
        // Chips are read before one is chosen, so the card stays longer.
        assertTrue(ui.readingMillis() > ui.copy(chips = emptyList()).readingMillis())
    }

    @Test
    fun `the answer is in the card once`() {
        // The use review, U14. The engine's card of an answer without details has the answer as its body, and the chip
        // read "מה השעה · השעה 12:00." above the title "השעה 12:00".
        val time = Response.Done("השעה 12:00.", ResultCard("מה השעה", "השעה 12:00.", "time.now")).toResultUi("אחר")
        assertEquals("מה השעה", time.interpretation)
        assertEquals("השעה 12:00.", time.title)
        assertEquals(null, time.body)
        // The same for an answer of several lines, a detail that the answer says, and a question before doing it.
        val day = "זמני היום\nזריחה: 06:30\nשקיעה: 16:38"
        assertEquals("זמני היום", Response.Done(day, ResultCard("זמני היום", day)).toResultUi("אחר").interpretation)
        assertEquals("מחשבון", Response.Done("זה 60.", ResultCard("מחשבון", "60")).toResultUi("אחר").interpretation)
        val sms = "שליחת SMS: אמא, אני בדרך"
        val confirm = Response.NeedsConfirmation("$sms. לבצע?", ResultCard("שליחת SMS", sms), "t").toResultUi("אחר")
        assertEquals("שליחת SMS", confirm.interpretation)
    }

    @Test
    fun `what waits behind the lock offers to unlock the phone`() {
        val say = "הטלפון נעול. לבקשה הזו צריך קודם לפתוח את הנעילה."
        val locked = Response.Failed(say, PrivacyGate.LOCKED).toResultUi("אחר")
        assertEquals(listOf(ResultAction.UNLOCK), locked.actions)
        assertEquals("nothing went wrong", ResultTone.INFO, locked.tone)
        assertEquals("הטלפון נעול.", locked.title)
        assertEquals(listOf("לבקשה הזו צריך קודם לפתוח את הנעילה."), locked.lines)
    }

    @Test
    fun `the interpretation chip reads the title, then the first line of the body`() {
        // The design review, D22: "תזכורת · מחר 08:00 · לקנות חלב", as in the sketch.
        val card = ResultCard(title = "תזכורת · מחר 08:00", body = "לקנות חלב", toolId = "reminders.create")
        assertEquals("תזכורת · מחר 08:00 · לקנות חלב", Response.Done("כיוונתי.", card).toResultUi("אחר").interpretation)
        assertEquals(
            "פתק · קניות",
            Response.Done(
                "שמרתי.",
                ResultCard(title = "פתק", body = "קניות\nחלב, ביצים"),
            ).toResultUi("אחר").interpretation,
        )
        assertEquals(
            "פנס · דלוק",
            Response.Done("הדלקתי.", ResultCard(title = "פנס · דלוק")).toResultUi("אחר").interpretation,
        )
        assertEquals(null, Response.Done("שלום.", null).toResultUi("אחר").interpretation)
    }
}
