package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.builtins.TriggerPlace
import io.github.efrul.ozersheli.designsystem.component.ResultTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.PrivacyGate
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.engine.ResultRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ResultUiTest {
    @Test
    fun `a chip shows its tool's icon, else its category's`() {
        // The engine fills ResultCard.icon with the category's icon (skills/categories.yaml).
        fun icon(toolId: String?, category: String?) = iconOf(toolId, category)
        assertEquals(ShortcutIcon.ZMANIM.symbol, icon("zmanim.get", "calendar_month"))
        assertEquals(OzerIcons.Reminder, icon("reminders.create", "checklist"))
        assertEquals(OzerIcons.Checklist, icon("lists.add", "checklist"))
        // An imported tool with an unknown prefix gets its category's icon, and an unknown category the sparkle.
        assertEquals(OzerIcons.Month, icon("omer.count", "calendar_month"))
        assertEquals(OzerIcons.Sparkle, icon("omer.count", "rocket"))
        assertEquals(OzerIcons.Sparkle, icon(null, null))
    }

    @Test
    fun `something done is marked, and an answer or a question is not`() {
        fun done(say: String, card: ResultCard, rows: List<ResultRow> = emptyList()) =
            Response.Done(say, card, rows = rows).toResultUi("אחר").done
        assertTrue(done("הדלקתי את הפנס.", ResultCard("פנס", toolId = "torch.set", done = true)))
        assertEquals(false, done("השעה 23:18.", ResultCard("מה השעה", toolId = "time.now")))
        // phone.call is an action, and with two of them it only asks.
        val call = ResultCard("התקשרות לאיש קשר", toolId = "phone.call", done = true)
        assertEquals(false, done("לאיזה נועם? נועם לוי או נועם כהן?", call, listOf(ResultRow("נועם לוי"))))
    }

    @Test
    fun `a question with rows waits for its answer, and a list does not`() {
        val rows = listOf(ResultRow("נועם לוי", request = "להתקשר לנועם לוי"))
        val asked = Response.Done("לאיזה נועם? נועם לוי או נועם כהן?", rows = rows).toResultUi("אחר")
        assertTrue(asked.asks)
        assertEquals(false, asked.autoClose)
        assertEquals(false, Response.Done("השיחות האחרונות:\nנועם לוי, היום", rows = rows).toResultUi("אחר").asks)
        assertEquals("nothing to pick", false, Response.Done("מה נשמע?").toResultUi("אחר").asks)
    }

    @Test
    fun `a question at the end of an answer is under it, and waits`() {
        val rows =
            listOf(ResultRow("נועם לוי", request = "להתקשר לנועם לוי"), ResultRow("רונית", request = "להתקשר לרונית"))
        val calls = Response.Done(
            "השיחות האחרונות:\nנועם לוי, היום.\nרונית, אתמול.\nלחייג לאחת מהן?",
            rows = rows,
            ask = "לחייג לאחת מהן?",
        ).toResultUi("אחר")
        assertEquals("לחייג לאחת מהן?", calls.question)
        assertEquals("השיחות האחרונות:", calls.title)
        assertTrue(calls.asks)

        val last = Response.Done("השיחה האחרונה הייתה מאמא.\nלהתקשר לאמא?", ask = "להתקשר לאמא?").toResultUi("אחר")
        assertEquals("השיחה האחרונה הייתה מאמא.", last.title)
        assertEquals("said once", emptyList<String>(), last.lines)
        assertEquals("להתקשר לאמא?", last.question)
        assertEquals("it waits for the answer", false, last.autoClose)
    }

    @Test
    fun `times said in one sentence become rows`() {
        val say = "זמני היום בירושלים, י״ב בטבת: עלות השחר 05:18, " +
            "סוף זמן תפילה 09:24 לפי המג״א ו-10:00 לפי הגר״א, שקיעה 16:39."
        val day = Response.Done(say, ResultCard("כל זמני היום", say, "zmanim.day")).toResultUi("אחר")
        assertEquals("זמני היום בירושלים, י״ב בטבת", day.title)
        assertEquals(
            listOf(
                ResultRow("עלות השחר", value = "05:18"),
                ResultRow("סוף זמן תפילה", "לפי המג״א", "09:24"),
                ResultRow("סוף זמן תפילה", "לפי הגר״א", "10:00"),
                ResultRow("שקיעה", value = "16:39"),
            ),
            day.rows,
        )
        assertEquals("a list is looked at for as long as it takes", false, day.autoClose)
        // One time by two opinions.
        val prayer = Response.Done("סוף זמן תפילה מחר לפי המג״א: 09:34, ולפי הגר״א: 10:00.", null).toResultUi("אחר")
        assertEquals("סוף זמן תפילה מחר", prayer.title)
        assertEquals(listOf("לפי המג״א" to "09:34", "לפי הגר״א" to "10:00"), prayer.rows.map { it.title to it.value })
        // Two times without a title take the tool's name.
        val shabbat = Response.Done("הדלקת נרות ב-16:03, צאת השבת ב-17:20.", ResultCard("זמני שבת")).toResultUi("אחר")
        assertEquals("זמני שבת", shabbat.title)
        assertEquals(listOf("16:03", "17:20"), shabbat.rows.map { it.value })
        // A sentence with one time, or with something else in it, stays a sentence.
        assertEquals(emptyList<ResultRow>(), Response.Done("שקיעה ב-16:39.", null).toResultUi("אחר").rows)
        assertEquals(null, TimesInText.of("אזכיר לכם ב-08:00, ואז ב-09:00 שוב"))
    }

    @Test
    fun `the next of today's times is marked`() {
        val today = LocalDate.of(2026, 12, 22)
        val rows = listOf(ResultRow("זריחה", value = "06:36"), ResultRow("שקיעה", value = "16:39"))
        val title = "זמני היום בירושלים, י״ב בטבת"
        assertEquals(1, nextTime(title, rows, today, LocalTime.of(12, 0)))
        assertEquals(-1, nextTime(title, rows, today, LocalTime.of(20, 0)))
        // Of another day, none is next.
        assertEquals(-1, nextTime(title, rows, today.plusDays(1), LocalTime.of(12, 0)))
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
        assertEquals(
            listOf("א. ב. יהושע, מתוך ויקיפדיה.", "סופר ישראלי.", "נולד בירושלים."),
            AnswerParts.of("א. ב. יהושע, מתוך ויקיפדיה.\nסופר ישראלי. נולד בירושלים."),
        )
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
        // A tool's request can be edited; an answer without a tool cannot.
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
        // The use review, U14. The engine's card of an answer without details has the answer as its body.
        val time = Response.Done("השעה 12:00.", ResultCard("מה השעה", "השעה 12:00.", "time.now")).toResultUi("אחר")
        assertEquals("השעה 12:00.", time.title)
        assertEquals(null, time.body)
        // Before something is sent, the buttons ask what the voice asks.
        val sms = "שליחת SMS: אמא, אני בדרך"
        val confirm = Response.NeedsConfirmation("$sms. לבצע?", ResultCard("שליחת SMS", sms), "t").toResultUi("אחר")
        assertEquals("$sms.", confirm.title)
        assertEquals(null, confirm.body)
        // The rows of "עזרה" are its sentence, so that is not written over them.
        val help = Response.Done(
            "הנה כמה דברים שאפשר לבקש.",
            ResultCard("עזרה", "אפשר לבקש למשל: \"תתקשרו לאמא\"", "assistant.help"),
            rows = listOf(ResultRow("תתקשרו לאמא")),
        ).toResultUi("אחר")
        assertEquals("הנה כמה דברים שאפשר לבקש.", help.title)
        assertEquals(null, help.body)
    }

    /** screens.md §7, "מהקול": what waits to be saved can be changed in the editor first. */
    @Test
    fun `an automation can be edited before it is saved`() {
        val question = "לשמור אוטומציה? כשמחברים אוזניות: להדליק פנס"
        val asked = Response.NeedsConfirmation(question, ResultCard("אוטומציה חדשה", question), "t", saves = true)
        assertEquals(
            listOf(ResultAction.CANCEL, ResultAction.EDIT_AUTOMATION, ResultAction.CONFIRM),
            asked.toResultUi("אחר").actions,
        )
    }

    /** The answer sketches: who gets it and what it says are apart, and the button says what will happen. */
    @Test
    fun `a message is read before it goes out`() {
        fun ask(tool: String, vararg said: Pair<String, String>) = Response.NeedsConfirmation(
            "הודעה: אמא, אני בדרך. לבצע?",
            ResultCard("הודעה", "הודעה: אמא, אני בדרך", tool, data = mapOf(*said)),
            "t",
        ).toResultUi("אחר")

        val sms = ask("sms.compose", "contact" to "אמא", "text" to "אני בדרך", "app" to "sms")
        assertEquals(Outgoing("אמא", "אני בדרך"), sms.outgoing)
        assertEquals(listOf(ResultAction.CANCEL, ResultAction.SEND), sms.actions)
        assertTrue("the words can be fixed", sms.editable)
        assertEquals(Outgoing("דני", "כן"), ask("notifications.reply", "from" to "דני", "text" to "כן").outgoing)
        // The place of the phone has no words of its own.
        val place = ask("map.send", "contact" to "אמא")
        assertEquals(null, place.outgoing)
        assertEquals(ResultAction.SEND, place.actions.last())

        val delete = ask("notes.delete", "note" to "קוד הכניסה")
        assertEquals(null, delete.outgoing)
        assertEquals(ResultAction.DELETE, delete.actions.last())
        assertEquals(ResultAction.DELETE, ask("minyan.remove", "prayer" to "arvit").actions.last())
        assertEquals(ResultAction.DELETE, ask("lists.delete", "list" to "קניות").actions.last())
        assertEquals(ResultAction.CONFIRM, ask("translate.screen").actions.last())
    }

    @Test
    fun `an action that found nothing to do has no check of something done`() {
        val card = ResultCard("", toolId = "timer.add", done = true)
        fun done(say: String) = Response.Done(say, card).toResultUi("אחר").done
        assertTrue(done("הוספתי 5 דקות לטיימר."))
        listOf("אין טיימר פעיל.", "לא מצאתי טיימר בשם \"פסטה\".", "כבר יש רשימה בשם סופר.").forEach {
            assertEquals(it, false, done(it))
        }
    }

    @Test
    fun `a request that did not work can be fixed, and is tried again only when that can help`() {
        fun failed(reason: String) = Response.Failed("לא הצלחתי.", reason).toResultUi("אחר")
        assertEquals(listOf(ResultAction.EDIT), failed("moovidos: to_not_found").actions)
        assertEquals(listOf(ResultAction.RETRY), failed("moovidos: timeout").actions)
        assertEquals(listOf(ResultAction.GRANT_LOCATION), failed("permission ACCESS_FINE_LOCATION").actions)
        assertEquals(listOf(ResultAction.PLACES), failed("no position saved for home").actions)
        assertEquals(listOf(ResultAction.PLACES), failed("unknown place 'סבתא'").actions)
        assertEquals(listOf(ResultAction.EDIT), failed(TriggerPlace.UNKNOWN_WAY).actions)
        assertTrue(failed("moovidos: timeout").editable)
        assertTrue(Response.NotUnderstood("לא הבנתי.").toResultUi("אחר").editable)
        // What is typed after a question is its answer, and not the request again.
        assertEquals(false, Response.NeedsInput("לכמה זמן?", "duration", emptyList()).toResultUi("אחר").editable)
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
}
