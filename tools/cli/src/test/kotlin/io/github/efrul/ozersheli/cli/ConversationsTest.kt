package io.github.efrul.ozersheli.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
import kotlin.io.path.writeText

/**
 * Whole conversations with the official packs, as `ozer run --reply` has them: where a question, its answer and the
 * request before them meet. Each was a mistake that was seen in use, with other names and words.
 */
class ConversationsTest {
    /** What is [said] one after the other on a Friday morning, what the last answer has in it ([answer]), and not. */
    data class Talk(val said: List<String>, val answer: String, val not: String? = null) {
        override fun toString() = said.joinToString(" | ")
    }

    @ParameterizedTest
    @MethodSource("talks")
    fun `the last answer is about all that was said`(talk: Talk) {
        val replies = talk.said.drop(1).flatMap { listOf("--reply", it) }
        val run = runCli(Path.of("../.."), "run", talk.said.first(), *replies.toTypedArray(), "--now", NOW)
        assertEquals(ExitCode.OK, run.code, run.toString())
        val last = run.out.substringAfterLast("Reply: ")
        assertTrue(talk.answer in last, run.out)
        if (talk.not != null) assertFalse(talk.not in last, run.out)
    }

    @Test
    fun `a file of requests gives a line for each, every one a conversation of its own`(@TempDir dir: Path) {
        val file = dir.resolve("asked.txt").apply { writeText("מה השעה\n\nתזכיר לי לקנות חלב\tמחר בשמונה\nבשמונה\n") }
        val run = runCli(Path.of("../.."), "run", "--requests", "$file", "--now", NOW)
        assertEquals(ExitCode.OK, run.code, run.toString())
        val lines = run.out.trim().lines()
        assertEquals("מה השעה\tdoes time.now {}", lines[0])
        assertEquals("תזכיר לי לקנות חלב|מחר בשמונה", lines[1].split("\t")[0])
        assertTrue("asks reminders.create.when" in lines[1].split("\t")[1], lines[1])
        assertTrue(lines[1].split("\t")[2].startsWith("does reminders.create"), lines[1])
        // The question of the line before is not open here.
        assertFalse("reminders.create {" in lines[2], lines[2])
        assertEquals(3, lines.size)
    }

    /** What follows a request may be a part of one, and is read with it (docs/nlu/README.md, "הקשר ודיאלוג"). */
    @Test
    fun `what comes after a request goes on from it`(@TempDir dir: Path) {
        val file = dir.resolve("asked.txt").apply { writeText(FOLLOWED.keys.joinToString("\n")) }
        val run = runCli(Path.of("../.."), "run", "--requests", "$file", "--now", NOW)
        val done = run.out.trim().lines().associate { it.substringBefore('\t') to it.substringAfterLast('\t') }
        val wrong = FOLLOWED.filter { (said, expected) -> done[said.replace('\t', '|')]?.startsWith(expected) != true }
        assertEquals(emptyMap<String, String>(), wrong.mapValues { (said, _) -> done[said.replace('\t', '|')] })
    }

    companion object {
        private val FOLLOWED = mapOf(
            // Another day, place or line of the same question. "מחר?" alone goes on only from a question.
            "מתי השקיעה\tומחר?" to """does zmanim.get {"date":"2026-12-26","which":"sunset"}""",
            "מה יש לי היום ביומן\tמחר?" to """does calendar.events {"date":"2026-12-26"}""",
            "מה יש לי היום ביומן\tומה עם מחרתיים?" to """does calendar.events {"date":"2026-12-27"}""",
            "קו 71 בתחנה 1234\tובתחנה 5678?" to """does moovidos.stop_line {"code":5678,"line":71}""",
            "קו 71 בתחנה 1234\tוקו 5?" to """does moovidos.stop_line {"code":1234,"line":5}""",
            "מה ברשימת הקניות\tובמטלות?" to """does lists.show {"list":{"query":"מטלות"}}""",
            "מה המספר של דוד\tושל רונית?" to """does contacts.number {"contact":{"query":"רונית"}}""",
            // The tool of the Hebrew date has no day, and another one of its pack does.
            "מה התאריך העברי\tומחר?" to """does hebcal.convert {"date":"2026-12-26"}""",
            // An action once more, with another value.
            "תכוונו שעון לשבע\tולשמונה" to """does alarm.set {"time":"08:00"}""",
            "תפעילו טיימר לעשר דקות\tועוד אחד לעשרים דקות" to """does timer.set {"duration":1200}""",
            "תוסיפו חלב לרשימה\tוגם ביצים" to """does lists.add {"item":"ביצים"""",
            "תגבירו את הווליום\tעוד קצת" to """does volume.adjust {"direction":"up"}""",
            // A request of its own is no value of the last one.
            "תוסיפו חלב לרשימה\tומה השעה?" to "does time.now {}",
            "תוסיפו חלב לרשימה\tותמחקו את הביצים" to "offers lists.remove",
            "מה יש לי ביומן\tפנס" to "does torch.",
            // Who, where and what was named before.
            "מה המספר של רונית\tתתקשרו אליה" to """does phone.call {"contact":{"query":"רונית"}}""",
            "תתקשרו לרונית\tותשלחו לה הודעה שאני בדרך" to "confirms sms.compose: הודעה: רונית, אני בדרך",
            "תחנה 1234\tלהתקשר אליהם" to """does moovidos.call {"code":1234}""",
            "תנווטו לחיפה\tתנווטו לשם" to """does navigate.to {"destination":{"query":"חיפה"}}""",
            // Another pack's tool, that takes who was asked about.
            "מה המספר של אמא\tתשלחו אותו לרונית" to
                """confirms contacts.send_number: שליחת מספר של איש קשר: רונית, אמא. לבצע?""",
            // And in one request.
            "תתקשרו לאמא ותגידו לה שאני מאחר" to
                "confirms null: התקשרות לאיש קשר: אמא, ואז הודעה: אמא, אני מאחר. לבצע?",
            "תמצאו את המספר של דני ותתקשרו אליו" to
                """does contacts.number {"contact":{"query":"דני"}}, then phone.call {"contact":{"query":"דני"}}""",
            "תדליקו את הפנס\tתכבו אותו" to """does torch.set {"state":"off"}""",
            "תתקשרו אליו" to "asks phone.call.contact",
            "תתקשרו אליו\tלאמא" to """does phone.call {"contact":{"query":"אמא"}}""",
            // Where to, and nothing else.
            "חיפה" to "offers navigate.to (ניווט ליעד: חיפה), map.show (מקום במפה: חיפה), moovidos.route (",
            "הרצל ארבע עשרה, חולון" to "offers navigate.to (ניווט ליעד: הרצל 14, חולון), map.show",
            "מחיפה לתל אביב" to "offers navigate.route (מסלול ממקום למקום: חיפה, תל אביב), moovidos.route_from (",
            "חיפה\tבמפה" to """does map.show {"destination":{"query":"חיפה"}}""",
            "חיפה\tבאוטובוס" to """does moovidos.route {"destination":{"query":"חיפה"}}""",
            "מתי הרכבת לחיפה\tולתל אביב?" to """does moovidos.route {"destination":{"query":"תל אביב"}}""",
            "אוטובוס לחיפה\tומאשקלון?" to
                """does moovidos.route_from {"destination":{"query":"חיפה"},"origin":{"query":"אשקלון"}}""",
            // When it is.
            "כמה זמן נשאר לפורים\tמתי זה?" to """does hebcal.next {"event":"purim"}""",
            "מתי השקיעה\tמתי זה?" to "says שקיעה",
            // "כן" with more, and a "מה?" that is not to the assistant.
            "תפעילו זוהר כהן\tכן, זוהר כהן" to """does music.play {"query":"זוהר כהן"}""",
            "תתקשרו לרונית. מה?" to """does phone.call {"contact":{"query":"רונית"}}""",
        )

        private const val NOW = "2026-12-25T09:00"

        @JvmStatic
        fun talks() = listOf(
            // The time was said, and what to do was not.
            Talk(
                listOf("תזכירו לי שעה לפני הדלקת נרות", "לכבות את הדוד"),
                "כיוונתי תזכורת היום ב-15:01: לכבות את הדוד",
            ),
            // An hour that moves with the sun has no hour of the clock: it is an automation.
            Talk(
                listOf("תזכירו לי כל יום שישי", "לבדוק את השעון", "עשרים דקות לפני זמן מנחה גדולה"),
                "לשמור אוטומציה? כל יום שישי, 20 דקות לפני מנחה גדולה: תזכורת חדשה: לבדוק את השעון",
            ),
            // So is the midnight of a prayer. "כל לילה" says how often, and no hour beside the one that is said.
            Talk(
                listOf("תזכיר לי כל יום קריאת שמע 20 דקות לפני חצות"),
                "לשמור אוטומציה? בכל פעם, 20 דקות לפני חצות הלילה: תזכורת חדשה: קריאת שמע",
                not = "היום ב-",
            ),
            Talk(
                listOf("תזכיר לי כל לילה קריאת שמע 20 דקות לפני חצות"),
                "לשמור אוטומציה? בכל פעם, 20 דקות לפני חצות הלילה: תזכורת חדשה: קריאת שמע",
            ),
            Talk(
                listOf("תזכיר לי כל ערב להתפלל מנחה עשרים דקות לפני השקיעה"),
                "לשמור אוטומציה? בכל פעם, 20 דקות לפני השקיעה: תזכורת חדשה: להתפלל מנחה",
            ),
            // All that was said is when: what to do is asked, and an hour by the sun makes it an automation.
            Talk(listOf("תזכירו לי כל יום חצי שעה לפני חצות"), "על מה להזכיר?"),
            Talk(
                listOf("תזכירו לי כל יום חצי שעה לפני חצות", "לכבות את האור"),
                "כיוונתי תזכורת כל יום ב-23:30: לכבות את האור",
            ),
            Talk(
                listOf("תזכירו לי כל יום חצי שעה לפני השקיעה", "להתפלל מנחה"),
                "לשמור אוטומציה? בכל פעם, חצי שעה לפני השקיעה: תזכורת חדשה: להתפלל מנחה",
            ),
            Talk(listOf("תזכירו לי", "להתקשר לרופא", "מחר בעשר"), "כיוונתי תזכורת מחר ב-10:00: להתקשר לרופא"),
            // What comes after the comma is which reminder, and with "ו" it is the next request.
            Talk(listOf("תבטלו את התזכורת, להתקשר לרופא"), "\"text\":\"להתקשר לרופא\"", not = "phone.dial"),
            Talk(listOf("תבטל את התזכורת ותתקשר לסבתא"), "\"name\":\"סבתא\"", not = "\"day\":\"\",\"text\":\"ותתקשר"),
            // A new list, and one thing after another until "זהו". What there is to do goes into it, and calls nobody.
            Talk(listOf("רשימה חדשה בית ספר", "מחברות"), "\nעוד משהו?"),
            Talk(listOf("רשימה חדשה בית ספר", "מחברות", "להתקשר למורה"), "הוספתי: להתקשר למורה."),
            Talk(listOf("רשימה חדשה בית ספר", "מחברות", "זהו"), "בסדר."),
            Talk(listOf("רשימה חדשה בית ספר", "מחברות ועפרונות וזהו"), "הוספתי: מחברות ועפרונות.", not = "עוד משהו?"),
            Talk(listOf("רשימה חדשה בית ספר", "מחברות", "מה השעה"), "time.now"),
            // A number and what it is for, and no bus.
            Talk(listOf("טיימר", "5 לפסטה"), "done", not = "מובידוס"),
            // "לילה" is in the name of the mode, and no part of the day that the hour goes on with.
            Talk(
                listOf("תפעיל מצב לילה כל יום ב-22:00"),
                "לשמור אוטומציה? כל יום ב-22:00: הדלקה וכיבוי של הגדרה: מצב כהה, תדליק",
            ),
            Talk(listOf("תדליק אור לילה ב-22:00"), "פעם אחת, היום ב-22:00: הדלקה וכיבוי של הגדרה: אור לילה, תדליק"),
            // An option by its name.
            Talk(
                listOf("אני צריכה להגיע לבית הכנסת הגדול", "ניווט ליעד"),
                "פתחתי ניווט לבית הכנסת הגדול",
            ),
        )
    }
}
