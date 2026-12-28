package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantOverlay
import io.github.efrul.ozersheli.assist.AssistantPhase
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.assist.toChips
import io.github.efrul.ozersheli.assist.toResultUi
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.PrivacyGate
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.engine.ResultRow
import io.github.efrul.ozersheli.engine.Suggestion
import io.github.efrul.ozersheli.events.DayPlan
import io.github.efrul.ozersheli.executors.Agenda
import io.github.efrul.ozersheli.executors.DayNames
import io.github.efrul.ozersheli.executors.planData
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The assistant window (docs/design/screens.md §2–3) over an app: opening, listening, a result, "did you mean". A result
 * shows the request it answers, spoken or typed, above it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class AssistantScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun overlay(
        name: String,
        state: AssistantUiState,
        dark: Boolean = false,
        suggestions: List<ChipItem> = emptyList(),
    ) = compose.capture(name, preset = StylePresets.Expressive, dark = dark) {
        // Stands in for the app below the translucent assistant window.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AssistantOverlay(state = state, level = { 0.55f }, suggestions = suggestions, onEvent = {})
        }
    }

    /** Opened by tap: the pill with the suggested actions above it, ranked on the device (screens.md §3). */
    @Test
    fun idle() = overlay("assistant_idle", AssistantUiState(), suggestions = SampleData.suggestions.toChips())

    /**
     * Opened over a chat whose text the phone shares (U33, screens.md §3, the sketch overlay-idle): save it as a note,
     * a reminder about it, go to the address on it, read it aloud. The address is made up.
     */
    @Test
    fun idleOverScreen() = overlay(
        "assistant_idle_screen",
        AssistantUiState(),
        suggestions = listOf(
            ChipItem("שמירה כפתק", OzerIcons.Note, "say:לשמור את מה שעל המסך כפתק"),
            ChipItem("תזכורת על זה", OzerIcons.Reminder, "say:להזכיר לי על זה"),
            ChipItem("ניווט לרחוב הרצל 12, רמת גן", OzerIcons.Navigation, "say:לנווט לרחוב הרצל 12, רמת גן"),
            ChipItem("להקריא את המסך", OzerIcons.Voice, "say:להקריא את המסך"),
        ),
    )

    @Test
    fun listening() = overlay(
        "assistant_listening",
        AssistantUiState(phase = AssistantPhase.LISTENING, text = "תזכיר לי מחר בשמונה"),
    )

    @Test
    fun result() = overlay(
        "assistant_result",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "תזכיר לי מחר בשמונה לקנות חלב",
            heard = "תזכיר לי מחר בשמונה לקנות חלב",
            heardByVoice = true,
            result = Response.Done(
                say = "כיוונתי תזכורת למחר ב-08:00.",
                card = ResultCard(
                    title = "תזכורת · מחר 08:00",
                    body = "לקנות חלב",
                    toolId = "reminders.add",
                    icon = "alarm",
                    actions = listOf("open"),
                ),
                undoable = true,
                // As core.reminders offers it for a reminder before the evening.
                followUps = listOf(
                    FollowUp("להזכיר גם בערב", "להזכיר לי מחר בערב לקנות חלב", toolId = "reminders.create"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /** A long answer: a short title, then a line for each other part (screens.md §3). */
    @Test
    fun resultLines() = overlay(
        "assistant_result_lines",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "בוקר טוב",
            heard = "בוקר טוב",
            heardByVoice = true,
            result = Response.Done(
                say = "בוקר טוב! היום ח׳ בטבת תשפ״ז, פרשת ויגש. סוף זמן קריאת שמע לפי המג״א: 08:25, ולפי הגר״א: " +
                    "09:04. יש תזכורת אחת: היום 18:00 לקנות חלב. הסוללה ב-76%.",
                card = ResultCard(title = "בוקר טוב", toolId = "assistant.morning", icon = "assistant"),
                // As core.assistant offers them after the morning summary.
                followUps = listOf(
                    FollowUp("התזכורות של היום", "אילו תזכורות יש לי היום", toolId = "reminders.list"),
                    FollowUp("הדף היומי", "מה הדף היומי", toolId = "hebcal.daf_yomi"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /**
     * An answer in rows (screens.md §18, pack-format.md §5.10), as core.calls gives "למי לא חזרתי": its first sentence,
     * then a row for each call, which calls back when tapped. Names and numbers are made up.
     */
    @Test
    fun resultRows() = overlay(
        "assistant_result_rows",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            heard = "למי לא חזרתי",
            heardByVoice = true,
            result = Response.Done(
                say = "3 מחכים לשיחה חוזרת:\nיעל כהן, היום ב-14:32, 2 שיחות.\n050-123-4567, היום ב-12:05.\n" +
                    "נועם ומיכל, ביום שני ב-08:00.\nלחייג לאחת מהן?",
                ask = "לחייג לאחת מהן?",
                card = ResultCard(title = "שיחות שלא חזרתי אליהן", toolId = "calls.unreturned", icon = "call"),
                rows = listOf(
                    ResultRow("יעל כהן", "היום ב-14:32 · 2 שיחות", icon = "call", request = "להתקשר ליעל כהן"),
                    ResultRow("050-123-4567", "היום ב-12:05", icon = "call", request = "להתקשר ל-050-123-4567"),
                    ResultRow("נועם ומיכל", "ביום שני ב-08:00", icon = "call", request = "להתקשר לנועם ומיכל"),
                ),
                followUps = listOf(
                    FollowUp("להתקשר", "להתקשר ליעל כהן", toolId = "phone.call"),
                    FollowUp("יומן השיחות", "לפתוח את יומן השיחות", toolId = "calls.log"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /** "תחנות קו 71": each stop with how far it is, and at its end a button that calls the lines' centre about it. */
    @Test
    fun resultLineStops() = overlay(
        "assistant_result_line_stops",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            heard = "תחנות קו 71",
            heardByVoice = true,
            result = Response.Done(
                say = "התחנות הקרובות של קו 71:\nסילבר/הדקל, 120 מ׳\nהגפן/הרימון, 350 מ׳\nכיכר השעון, 1.2 ק״מ",
                card = ResultCard(title = "תחנות של קו", toolId = "moovidos.line_stops", icon = "navigation"),
                rows = listOf(
                    lineStop("סילבר/הדקל", "120 מ׳ · קווים 12, 71 ו-480", 2186),
                    lineStop("הגפן/הרימון", "350 מ׳ · קווים 71 ו-74", 2190),
                    lineStop("כיכר השעון", "1.2 ק״מ · קו 71", 3519),
                ),
                followUps = listOf(
                    FollowUp("כל התחנות במובידוס", "לפתוח במובידוס את קו 71", toolId = "moovidos.open_line"),
                    FollowUp("לאן נוסע קו 71", "לאן נוסע קו 71", toolId = "moovidos.line"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    private fun lineStop(name: String, detail: String, code: Int) = ResultRow(
        title = name,
        detail = detail,
        icon = "navigation",
        request = "קו 71 תחנה $code",
        call = "להתקשר למוקד הקווים של קו 71 בתחנה $code",
    )

    /**
     * A stop's departures in rows (screens.md §18, the sketch transit-stop), as app.moovidos gives them: "זמנים", a row
     * for each departure with the line on a tile, its direction and how soon at the end, and "קווים" by line and
     * direction. Moovidos has the timetable only.
     */
    @Test
    fun resultTransit() = overlay(
        "assistant_result_transit",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            heard = "מה יוצא מתחנה 2186",
            heardByVoice = true,
            result = Response.Done(
                say = "בתחנה סילבר/הדקל:\nקו 71 לגילה: בעוד 4 דקות (08:04), ואחריו ב-08:19\nקו 12 לגבעת רם: בעוד 7 " +
                    "דקות (08:07)\nקו 480 לתל אביב: ב-08:35\nקו 74 לרמות: מחר ב-05:42",
                card = ResultCard(
                    title = "זמני יציאה בתחנה",
                    toolId = "moovidos.stop",
                    icon = "navigation",
                    data = mapOf(
                        "code" to "2186",
                        "name" to "סילבר/הדקל",
                        "call" to "להתקשר למוקד הקווים של תחנה 2186",
                        "departures" to emptyList<Any>(),
                        "items" to listOf(
                            departure("71", "גילה", "4 דק׳", "לפי הלוח · ואז 08:19"),
                            departure("12", "גבעת רם", "7 דק׳"),
                            departure("480", "תל אביב", "08:35"),
                            departure("74", "רמות", "מחר 05:42"),
                        ),
                    ),
                ),
                rows = listOf(
                    ResultRow("לגילה", "לפי הלוח", "4 דק׳", badge = "71", request = "קו 71 תחנה 2186"),
                    ResultRow("לגבעת רם", "לפי הלוח", "7 דק׳", badge = "12", request = "קו 12 תחנה 2186"),
                    ResultRow("לגילה", "לפי הלוח", "08:19", badge = "71", request = "קו 71 תחנה 2186"),
                    ResultRow("לתל אביב", "לפי הלוח", "08:35", badge = "480", request = "קו 480 תחנה 2186"),
                    ResultRow("לרמות", "לפי הלוח", "מחר 05:42", badge = "74", request = "קו 74 תחנה 2186"),
                ),
                followUps = listOf(
                    FollowUp("לפתוח במובידוס", "לפתוח במובידוס את תחנה 2186", toolId = "moovidos.open_stop"),
                    FollowUp("להתקשר למוקד", "להתקשר למוקד הקווים של תחנה 2186", toolId = "moovidos.call"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /**
     * A trip on a time line (screens.md §18, the sketch transit-trip): the time of each step, a dot, and what to do; a
     * ride joined by a full line, a walk by a dotted one. It was opened from a row, so "חזרה" brings that card back.
     */
    @Test
    fun resultTrip() {
        val trip = Response.Done(
            say = "הדרך המומלצת:\nקו 71 מסילבר ב-08:14\nואז קו 68 מהמרכז ב-08:31\nמגיעים ב-08:53, אחרי 43 דקות.",
            card = ResultCard(
                title = "מסלול בתחבורה ציבורית",
                toolId = "moovidos.route",
                icon = "navigation",
                data = mapOf(
                    "to" to "הר הצופים",
                    "trips" to listOf(
                        way(
                            "08:10",
                            "08:53",
                            43,
                            listOf(ride("71", "סילבר", "המרכז", "08:14"), ride("68", "המרכז", "הר הצופים", "08:31")),
                        ),
                        way("08:22", "09:14", 52, listOf(ride("4", "סילבר", "הר הצופים", "08:27"))),
                    ),
                ),
            ),
            rows = listOf(
                ResultRow("הליכה לסילבר", value = "08:10", icon = "navigation"),
                ResultRow("קו 71 מסילבר", value = "08:14", badge = "71"),
                ResultRow("קו 68 מהמרכז", value = "08:31", badge = "68"),
                ResultRow("הר הצופים", value = "08:53", icon = "navigation"),
            ),
        ).toResultUi(OTHER)
        overlay(
            "assistant_result_trip",
            AssistantUiState(
                phase = AssistantPhase.RESULT,
                heard = "איך מגיעים להר הצופים באוטובוס",
                result = trip.copy(actions = listOf(ResultAction.BACK) + trip.actions),
                back = AssistantUiState(),
            ),
        )
    }

    /**
     * "מה יש לי היום" (screens.md §18): the day on a leaf of the calendar, and what is on it by the hour. What passed is
     * faded, the next one stands out, and a reminder that waits since the morning has its hour in the error color.
     */
    @Test
    fun agendaDay() = agenda(
        name = "assistant_agenda_day",
        heard = "מה יש לי היום",
        plans = listOf(DayPlan(TODAY, dayEntries)),
        text = { Agenda.day(it.single(), NOW) },
        followUps = listOf(
            FollowUp("ומה מחר?", "מה יש לי מחר", toolId = "calendar.events"),
            FollowUp("להוסיף ליומן", "להוסיף ליומן ", toolId = "calendar.add", prefill = true),
        ),
    )

    /** "מה יש לי השבוע": day after day, each under its name, and a reminder of every day once. */
    @Test
    fun agendaWeek() = agenda(
        name = "assistant_agenda_week",
        heard = "מה יש לי השבוע",
        plans = listOf(
            DayPlan(TODAY, dayEntries.takeLast(2)),
            DayPlan(
                TODAY.plusDays(1),
                listOf(
                    DayEntry("יום הולדת לדנה", EntrySource.OURS, id = 11),
                    DayEntry("אסיפת הורים", EntrySource.OURS, at(19, 30), at(21, 0), id = 12, place = "בית הספר"),
                ),
            ),
            DayPlan(TODAY.plusDays(3), listOf(DayEntry("ארוחת שבת אצל סבתא", EntrySource.DEVICE, at(12, 30), id = 13))),
        ),
        text = { Agenda.days(it, "בשבוע הקרוב", NOW) },
    )

    /** A day with nothing on it: that is said, and it can be filled. The phone's calendar is not connected. */
    @Test
    fun agendaFree() = agenda(
        name = "assistant_agenda_free",
        heard = "מה יש לי מחר",
        plans = listOf(DayPlan(TODAY.plusDays(1), emptyList())),
        text = { Agenda.day(it.single(), NOW) },
        connect = true,
    )

    /** "בוקר טוב": what else there is to say, over the cards of the day. */
    @Test
    fun agendaMorning() = agenda(
        name = "assistant_agenda_morning",
        heard = "בוקר טוב",
        plans = listOf(DayPlan(TODAY, dayEntries.drop(1))),
        text = { Agenda.day(it.single(), TODAY.atTime(7, 40)) },
        before =
        "בוקר טוב! היום י״ג בטבת תשפ״ז, פרשת ויחי. סוף זמן קריאת שמע לפי המג״א: 08:28, ולפי הגר״א: 09:07. הסוללה " +
            "ב-76%. ",
        now = TODAY.atTime(7, 40),
    )

    private val dayEntries = listOf(
        DayEntry("להתקשר לבנק", EntrySource.REMINDER, at(8, 30), id = 1),
        DayEntry("ישיבת צוות", EntrySource.OURS, at(9, 0), at(10, 0), id = 2),
        DayEntry("רופא שיניים", EntrySource.DEVICE, at(14, 40), at(15, 20), id = 3, place = "הרצל 12, רמת גן"),
        DayEntry("לקחת תרופה", EntrySource.REMINDER, at(20, 0), repeat = "DAILY", id = 4),
    )

    private fun at(hour: Int, minute: Int): LocalTime = LocalTime.of(hour, minute)

    private fun agenda(
        name: String,
        heard: String,
        plans: List<DayPlan>,
        text: (List<DayPlan>) -> String,
        followUps: List<FollowUp> = emptyList(),
        connect: Boolean = false,
        before: String = "",
        now: LocalDateTime = NOW,
    ) {
        val told = text(plans)
        val names = DayNames(HebrewDates(), CalendarDates.BOTH)
        overlay(
            name,
            AssistantUiState(
                phase = AssistantPhase.RESULT,
                heard = heard,
                heardByVoice = true,
                result = Response.Done(
                    say = before + told,
                    card = ResultCard(
                        title = "סדר היום",
                        toolId = "calendar.events",
                        icon = "calendar_month",
                        data = planData(plans, now, names) + mapOf("text" to told, "connect" to connect),
                    ),
                    followUps = followUps,
                ).toResultUi(OTHER),
            ),
        )
    }

    /**
     * "לאיזה נועם?" (U7, screens.md §18, the sketch overlay-disambig): a row for each contact the name fits, with its
     * kind of number and the number; a tap calls it. Names and numbers are made up.
     */
    @Test
    fun whichContact() = overlay(
        "assistant_which_contact",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            heard = "תתקשר לנועם",
            heardByVoice = true,
            result = Response.Done(
                say = "לאיזה נועם? נועם לוי, נועם כהן או נועם ומיכל?",
                card = ResultCard(title = "התקשרות לאיש קשר", toolId = "phone.call", icon = "call"),
                rows = listOf(
                    ResultRow("נועם לוי", "נייד · 052-111-2222", icon = "person", request = "להתקשר לנועם לוי"),
                    ResultRow("נועם כהן", "בית · 03-555-3333", icon = "person", request = "להתקשר לנועם כהן"),
                    ResultRow("נועם ומיכל", "נייד · 054-666-7777", icon = "person", request = "להתקשר לנועם ומיכל"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /** An article out of the file of Wikipedia, with the rest of it a tap or "המשך" away (ADR-0023). */
    @Test
    fun wiki() = overlay(
        "assistant_wiki",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            heard = "מה זה פוטוסינתזה",
            heardByVoice = true,
            result = Response.Done(
                say = "פוטוסינתזה, מתוך ויקיפדיה.\nפוטוסינתזה היא התהליך שבו צמחים, אצות וחיידקים מסוימים הופכים את " +
                    "אנרגיית האור לאנרגיה כימית. בתהליך הם קולטים מים ופחמן דו-חמצני, ומייצרים סוכר וחמצן. כמעט כל " +
                    "החיים על פני כדור הארץ תלויים בו.",
                card = ResultCard(title = "מי היה ומה זה", toolId = "wiki.ask", icon = "lightbulb"),
                followUps = listOf(
                    FollowUp("המשך", "המשך", toolId = "wiki.more"),
                    FollowUp("לחפש ברשת", "לחפש בגוגל פוטוסינתזה", toolId = "web.search"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /** A name that a few articles have. */
    @Test
    fun wikiWhich() = overlay(
        "assistant_wiki_which",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            heard = "מה זה תות",
            heardByVoice = true,
            result = Response.Done(
                say = "לאיזו משמעות של תות הכוונה? תות (פרי), תות (סדרת טלוויזיה), תות (עץ), ועוד 2.",
                card = ResultCard(title = "מי היה ומה זה", toolId = "wiki.ask", icon = "lightbulb"),
                rows = listOf(
                    ResultRow("תות (פרי)", "פרי אדום של צמח רב-שנתי נמוך", request = "מה זה תות (פרי)"),
                    ResultRow("תות (סדרת טלוויזיה)", null, request = "מה זה תות (סדרת טלוויזיה)"),
                    ResultRow("תות (עץ)", "סוג של עצים ושיחים", request = "מה זה תות (עץ)"),
                ),
                followUps = listOf(FollowUp("לחפש ברשת", "לחפש בגוגל תות", toolId = "web.search")),
            ).toResultUi(OTHER),
        ),
    )

    /**
     * The longest answer there is, as core.hebcal gives it: on the mini phone its text scrolls, between a request, a
     * follow-up and a bar that stay (the use review, U5 and U14).
     */
    @Test
    fun longAnswer() {
        val say = "זמני היום בירושלים, ו׳ בטבת תשפ״ז: עלות השחר 05:04, משיכיר 05:32, זריחה 06:31, סוף זמן קריאת שמע " +
            "08:24 לפי המג״א ו-09:03 לפי הגר״א, סוף זמן תפילה 09:31 לפי המג״א ו-09:54 לפי הגר״א, חצות 11:36, מנחה " +
            "גדולה 12:01, מנחה קטנה 14:32, פלג המנחה 15:35, שקיעה 16:38, צאת הכוכבים 17:06."
        overlay(
            "assistant_long_answer",
            AssistantUiState(
                phase = AssistantPhase.RESULT,
                heard = "מה זמני היום",
                heardByVoice = true,
                result = Response.Done(
                    say = say,
                    card = ResultCard(title = "כל זמני היום", body = say, toolId = "zmanim.day"),
                    followUps = listOf(FollowUp("זמני שבת", "זמני שבת", toolId = "zmanim.shabbat")),
                ).toResultUi(OTHER),
            ),
        )
    }

    /** An automation that was asked for: it is saved, or opened in the editor first (screens.md §7, "מהקול"). */
    @Test
    fun saveAutomation() {
        val question = "לשמור אוטומציה? בכל פעם שמחברים אוזניות: פנס: תדליק, ואז עוצמה: 40%"
        overlay(
            "assistant_save_automation",
            AssistantUiState(
                phase = AssistantPhase.RESULT,
                heard = "כשמחברים אוזניות תדליק את הפנס ואז תשים עוצמה על 40",
                result = Response.NeedsConfirmation(question, ResultCard("אוטומציה חדשה", question), "t", saves = true)
                    .toResultUi(OTHER),
            ),
        )
    }

    /** A question of a spoken conversation, while its answer is listened to (the use review, U10). */
    @Test
    fun question() = overlay(
        "assistant_question",
        AssistantUiState(
            phase = AssistantPhase.LISTENING,
            heard = "תזכיר לי לקנות חלב",
            heardByVoice = true,
            result = Response.NeedsInput("מתי להזכיר?", "when", listOf("בעוד שעה", "הערב", "מחר בבוקר"))
                .toResultUi(OTHER),
        ),
    )

    /** Over the lock screen, a request that shows what is saved on the phone (the use review, U6). */
    @Test
    fun locked() = overlay(
        "assistant_locked",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            heard = "מה התזכורות שלי",
            heardByVoice = true,
            result = Response.Failed(
                say = "הטלפון נעול. לבקשה הזו צריך קודם לפתוח את הנעילה.",
                reason = PrivacyGate.LOCKED,
            ).toResultUi(OTHER),
        ),
    )

    /** A request that needs a permission not yet granted: the card asks for it (screens.md §2, item 7). */
    @Test
    fun access() = overlay(
        "assistant_access",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "מה יש לי מחר ביומן",
            heard = "מה יש לי מחר ביומן",
            heardByVoice = true,
            result = Response.Failed(
                say = "כדי לקרוא את היומן צריך גישה אליו.",
                reason = "permission android.permission.READ_CALENDAR",
            ).toResultUi(OTHER),
        ),
    )

    @Test
    fun resultDark() = overlay(
        "assistant_result_dark",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "תדליק את הפנס",
            heard = "תדליק את הפנס",
            result = Response.Done(
                say = "הדלקתי את הפנס.",
                card = ResultCard(title = "פנס · דלוק", toolId = "device.torch", icon = "torch"),
                undoable = true,
            ).toResultUi(OTHER),
        ),
        dark = true,
    )

    @Test
    fun didYouMean() = overlay(
        "assistant_did_you_mean",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "חלב",
            heard = "חלב",
            result = Response.DidYouMean(
                options = listOf(
                    Suggestion("להוסיף חלב לרשימת הקניות", "lists.add", "להוסיף חלב לרשימת הקניות"),
                    Suggestion("לכתוב פתק: חלב", "notes.add", "פתק חלב"),
                    Suggestion("לכוון תזכורת: חלב", "reminders.add", "תזכורת חלב"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    // The same, on the mini phone.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneIdle() = idle()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSaveAutomation() = saveAutomation()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneIdleOverScreen() = idleOverScreen()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneListening() = listening()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneResult() = result()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneResultLines() = resultLines()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneResultRows() = resultRows()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE_ZOOMED)
    fun miniPhoneResultTransit() = resultTransit()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneResultTrip() = resultTrip()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAgendaDay() = agendaDay()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAgendaWeek() = agendaWeek()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAgendaFree() = agendaFree()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAgendaMorning() = agendaMorning()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneWhichContact() = whichContact()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneLongAnswer() = longAnswer()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneWiki() = wiki()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneQuestion() = question()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneLocked() = locked()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAccess() = access()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneDidYouMean() = didYouMean()

    // What `transit.departures` and `transit.route` find, as the sheet reads it (Transit.kt).

    private fun departure(line: String, headsign: String, eta: String, detail: String = "לפי הלוח") = mapOf(
        "line" to line,
        "headsign" to headsign,
        "eta" to eta,
        "detail" to detail,
        "request" to "קו $line תחנה 2186",
        "call" to "להתקשר למוקד הקווים של קו $line בתחנה 2186",
    )

    private fun way(departure: String, arrival: String, minutes: Int, rides: List<Map<String, Any?>>) = mapOf(
        "departure" to departure,
        "arrival" to arrival,
        "minutes" to minutes,
        "day" to null,
        "legs" to listOf(mapOf("kind" to "walk", "minutes" to 4)) + rides + mapOf("kind" to "walk", "minutes" to 6),
    )

    private fun ride(line: String, from: String, to: String, departure: String) =
        mapOf("kind" to "ride", "line" to line, "from" to from, "to" to to, "departure" to departure, "minutes" to 15)

    private companion object {
        const val OTHER = "אחר…"

        // Wednesday, 13 Tevet.
        val TODAY: LocalDate = LocalDate.of(2026, 12, 23)
        val NOW: LocalDateTime = TODAY.atTime(14, 0)
    }
}
