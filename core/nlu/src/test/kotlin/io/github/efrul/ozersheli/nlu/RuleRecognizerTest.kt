package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.context
import io.github.efrul.ozersheli.nlu.Fixtures.recognizer
import io.github.efrul.ozersheli.nlu.template.TemplateSyntaxException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.DayOfWeek
import java.util.stream.Stream

/** End-to-end recognition against the fixture tools ([Fixtures]) and the real global lexicon. */
class RuleRecognizerTest {
    @ParameterizedTest(name = "{0} → {1}")
    @MethodSource("positives")
    fun `recognizes the request`(text: String, tool: String, params: Map<String, String>) {
        val results = recognizer.recognize(text, context)
        val top = results.firstOrNull()
        assertEquals(
            tool,
            top?.toolId,
            "top result for \"$text\": ${results.joinToString {
                it.toolId + " " + it.score
            }}",
        )
        top!!
        assertTrue(
            top.score >= NluConfig().executeThreshold,
            "score ${top.score} for \"$text\" (${top.matchedSentence})",
        )
        for ((name, expected) in params) {
            assertEquals(expected, top.params[name]?.let(::render), "param $name of \"$text\": ${top.params}")
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("negatives")
    fun `does not execute out-of-scope requests`(text: String, notTool: String?) {
        val top = recognizer.recognize(text, context).firstOrNull()
        if (notTool == null) {
            assertTrue(
                top == null || top.score < NluConfig().executeThreshold,
                "\"$text\" → ${top?.toolId} ${top?.score}",
            )
        } else {
            assertTrue(
                top?.toolId != notTool || top.score < NluConfig().executeThreshold,
                "\"$text\" → $notTool ${top?.score}",
            )
        }
    }

    @Test
    fun `fills missing required slots and the matched sentence`() {
        val top = recognizer.recognize("תזכיר לי לקנות חלב", context).first()
        assertEquals("reminders.create", top.toolId)
        assertEquals(listOf("when"), top.missing)
        assertEquals("~remind [<me>] [ש]{text}", top.matchedSentence)
        assertEquals(Source.RULES, top.source)
        assertEquals("לקנות חלב", render(top.params.getValue("text")))
    }

    @Test
    fun `a text that starts with ש keeps it, and the ש of a clause comes off`() {
        // "[ש]{text}": an unknown word used to lose its first letter ("יעור פסנתר").
        val texts = mapOf(
            "תזכיר לי מחר בארבע שיעור פסנתר" to "שיעור פסנתר",
            "תזכירי לי מחר בארבע שיפוצניק בבית" to "שיפוצניק בבית",
            "תזכיר לי מחר בארבע שדני בא" to "דני בא",
        )
        for ((request, text) in texts) {
            val top = recognizer.recognize(request, context).first()
            assertEquals("reminders.create", top.toolId, request)
            assertEquals(text, render(top.params.getValue("text")), request)
        }
    }

    @Test
    fun `a place named like a command is a destination`() {
        // "פתח" is also "open": the place used to be skipped and the request asked "did you mean".
        for (city in listOf("פתח תקווה", "פתח תקוה")) {
            val top = recognizer.recognize("תנווט ל$city", context).first()
            assertEquals("navigate.to", top.toolId)
            assertEquals(city, render(top.params.getValue("destination")))
            assertTrue(top.score >= NluConfig().executeThreshold, "score ${top.score}")
        }
    }

    @Test
    fun `a bare weekday after a construct noun is both the end of the text and the date`() {
        // "ארוחת שישי": the dinner of Friday, on Friday (2026-12-18).
        val dinner = recognizer.recognize("תזכיר לי ארוחת שישי בשבע", context).first()
        assertEquals("reminders.create", dinner.toolId)
        assertEquals("ארוחת שישי", render(dinner.params.getValue("text")))
        val friday = dinner.params.getValue("when") as SlotValue.DateTime
        assertEquals(java.time.LocalDate.of(2026, 12, 18), friday.dateTime.toLocalDate())
        // Not after other words, and not when the day is said with "ב".
        val milk = recognizer.recognize("תזכיר לי לקנות חלב שישי בשבע", context).first()
        assertEquals("לקנות חלב", render(milk.params.getValue("text")))
        val prefixed = recognizer.recognize("תזכיר לי ארוחת בשישי בשבע", context).first()
        assertEquals("ארוחת", render(prefixed.params.getValue("text")))
    }

    @Test
    fun `a form of one verb is no misspelling of another`() {
        val meeting = IntentSpec(
            "calendar.add",
            sentences = listOf("~schedule [לי] {title} {when}"),
            slots = mapOf("title" to SlotSpec(SlotType.TEXT, true), "when" to SlotSpec(SlotType.DATETIME, true)),
        )
        val recognizer = RuleRecognizer(listOf(meeting), Fixtures.global)
        fun reads(text: String) = recognizer.recognize(text, context).firstOrNull()?.score ?: 0.0
        assertTrue(reads("תזמני לי פגישה מחר בשש") > 0.9)
        assertTrue(reads("תתזמני לי פגישה מחר בשש") > 0.9)
        // To order, which has the letters of to schedule but for one.
        assertTrue(reads("תזמיני לי טיסה מחר בשש") < 0.5)
    }

    @Test
    fun `free text does not end with a repeat or start with what is left of a duration`() {
        val repeat = recognizer.recognize("תזכיר לי לשים את הפח כל יום ראשון", context).first()
        assertEquals("reminders.create", repeat.toolId)
        assertTrue(!render(repeat.params.getValue("text")).endsWith("כל יום"), "${repeat.params}")
        val duration = recognizer.recognize("תזכיר לי עשר דקות לשתות מים", context).first()
        assertTrue(duration.params["text"]?.let(::render)?.startsWith("דקות") != true, "${duration.params}")
        val hours = recognizer.recognize("תזכיר לי שעות פתיחה של הדואר מחר", context).first()
        assertEquals("שעות פתיחה של הדואר", render(hours.params.getValue("text")), "a unit not after a number")
    }

    @Test
    fun `free text does not start with how often a request repeats`() {
        fun spec(type: SlotType, prefer: TimePreference = TimePreference.FUTURE) = SlotSpec(type, true, null, prefer)
        val repeat = IntentSpec(
            "reminders.repeat",
            sentences = listOf("~remind [<me>] {days} {at} [ש]{text}", "~remind [<me>] {days} [ש]{text} {at}"),
            slots = mapOf(
                "days" to spec(SlotType.WEEKDAYS),
                "at" to spec(SlotType.TIME, TimePreference.DAYTIME),
                "text" to spec(SlotType.TEXT),
            ),
        )
        val withRepeat = RuleRecognizer(Fixtures.intents + repeat, Fixtures.global)
        for (text in listOf(
            "תזכיר לי כל שעתיים לשתות מים",
            "תזכיר לי כל שבוע בשמונה לשים את הפח",
            "תזכירי לי בכל 10 דקות לזוז",
            "תזכיר לי כל חצי שעה לבדוק את התנור",
            "תזכיר לי כל ראש חודש לקנות פרחים",
            "תזכיר לי כל פעם שאני יוצא לנעול את הדלת",
        )) {
            val words = text.split(" ")
            val howOften = words[words.indexOfFirst { it == "כל" || it == "בכל" } + 1]
            for (reading in withRepeat.recognize(text, context)) {
                val captured = reading.params["text"]?.let(::render) ?: continue
                assertTrue(!captured.startsWith(howOften), "\"$text\" → ${reading.toolId} ${reading.params}")
            }
        }
        val monthly = IntentSpec(
            "reminders.monthly",
            sentences = listOf("~remind [<me>] (כל|בכל) חודש [ש]{text}"),
            slots = mapOf("text" to spec(SlotType.TEXT)),
        )
        val withMonthly = RuleRecognizer(Fixtures.intents + monthly, Fixtures.global)
        val rent = withMonthly.recognize("תזכיר לי כל חודש לשלם ארנונה", context).first()
        assertEquals("reminders.monthly", rent.toolId)
        val roshChodesh = withMonthly.recognize("תזכיר לי כל ראש חודש לקנות פרחים", context)
        val threshold = NluConfig().executeThreshold
        val confident = roshChodesh.filter { it.toolId == "reminders.monthly" && it.score >= threshold }
        assertTrue(confident.isEmpty(), "the word after כל is not skipped: $confident")
        val evening = withRepeat.recognize("תזכיר לי כל ערב בתשע לנעול את הדלת", context).first()
        assertEquals("reminders.repeat", evening.toolId, "a part of day after כל is still the time")
        assertEquals("21:00", render(evening.params.getValue("at")))
        assertEquals("לנעול את הדלת", render(evening.params.getValue("text")))
    }

    @Test
    fun `a repeat at the end of the text is the schedule when more follows`() {
        fun spec(type: SlotType, prefer: TimePreference = TimePreference.FUTURE) = SlotSpec(type, true, null, prefer)
        val repeat = IntentSpec(
            "reminders.repeat",
            sentences = listOf(
                "~remind [<me>] {days} {at} [ש]{text}",
                "~remind [<me>] [ש]{text} {days} {at}",
                "~remind [<me>] (כל שבוע|בכל שבוע|פעם בשבוע) [{at}] [ש]{text}",
                "~remind [<me>] [ש]{text} (כל שבוע|בכל שבוע|פעם בשבוע) [{at}]",
            ),
            slots = mapOf(
                "days" to spec(SlotType.WEEKDAYS),
                "at" to spec(SlotType.TIME, TimePreference.DAYTIME),
                "text" to spec(SlotType.TEXT),
            ),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + repeat, Fixtures.global)
        for (text in listOf(
            "תזכיר לי לשים את הפח כל שבוע בשמונה",
            "תזכיר לי לנעול את הדלת כל ערב בתשע",
            "תזכיר לי לשים את הפח כל יום ראשון בשמונה",
            "תזכיר לי להשקות את העציצים בכל יום בשש",
        )) {
            for (reading in recognizer.recognize(text, context)) {
                val captured = reading.params["text"]?.let(::render) ?: continue
                val repeatAtEnd = Regex("(^| )ב?כל [^ ]+( ראשון)?$")
                assertFalse(repeatAtEnd.containsMatchIn(captured), "\"$text\" → ${reading.toolId} ${reading.params}")
            }
            assertEquals("reminders.repeat", recognizer.recognize(text, context).first().toolId, text)
        }

        // "כל שבוע ביום שלישי" names the day: it is not the start of the text.
        val tuesday = recognizer.recognize("תזכיר לי כל שבוע ביום שלישי בשמונה לשים את הפח", context).first()
        assertEquals(setOf(DayOfWeek.TUESDAY), (tuesday.params["days"] as SlotValue.Weekdays).days)
        assertEquals("08:00", render(tuesday.params.getValue("at")))
        assertEquals("לשים את הפח", render(tuesday.params.getValue("text")))

        // At the end of the request, the repeat can be the text's own.
        val note = recognizer.recognize("תרשום פתק לבדוק את המים כל יום", context).first()
        assertEquals("notes.create", note.toolId)
        assertEquals("לבדוק את המים כל יום", render(note.params.getValue("text")))
    }

    @Test
    fun `free text before more of the request does not end with a lone proclitic`() {
        for (reading in recognizer.recognize("תזכיר לי לשלם ועד בית כל חודש ב-10 בבוקר", context)) {
            val captured = reading.params["text"]?.let(::render) ?: continue
            assertFalse(captured.endsWith(" ב"), "${reading.toolId} ${reading.params}")
        }
        val vitamin = recognizer.recognize("תרשום פתק לקנות ויטמין ב", context).first()
        assertEquals("לקנות ויטמין ב", render(vitamin.params.getValue("text")), "at the end it can be the text's own")
    }

    @Test
    fun `free text keeps its last letter before a word with a proclitic of its own`() {
        // The letter was left out, and "פרק ב בפרדס" opened the book with no perek.
        val library = IntentSpec(
            "library.open",
            sentences = listOf("~open {text} (ב|עם) (ספרייה|פרדס)", "~open {text} (ב|עם) (ספרייה|פרדס) {when}"),
            slots = mapOf("text" to SlotSpec(SlotType.TEXT, true), "when" to SlotSpec(SlotType.TIME)),
        )
        val withLibrary = RuleRecognizer(listOf(library), Fixtures.global)
        for (letter in listOf("ב", "ה", "ו", "כ", "ל", "מ", "ש")) {
            val top = withLibrary.recognize("תפתח הלכות שבת פרק $letter בפרדס", context).first()
            assertEquals("הלכות שבת פרק $letter", render(top.params.getValue("text")))
        }
        val timed = withLibrary.recognize("תפתח הלכות שבת פרק ב בפרדס ב-10", context).first()
        assertEquals("הלכות שבת פרק ב", render(timed.params.getValue("text")))
        assertEquals("22:00", render(timed.params.getValue("when")))
    }

    @Test
    fun `without what must be said there is no reading`() {
        val library = Lexicon(
            rules = mapOf("library" to "(ספרייה|פרדס)", "in_library" to "(ב|עם) <library>"),
            lists = mapOf("work" to listOf(ListEntry("tanya", listOf("תניא")))),
        )

        fun read(sentence: String, text: String): List<Interpretation> {
            val intent = IntentSpec(
                "library.open",
                sentences = listOf(sentence),
                slots = mapOf(
                    "work" to SlotSpec(SlotType.ENUM, true, "work"),
                    "place" to SlotSpec(SlotType.TEXT),
                ),
                lexicon = library,
            )
            return RuleRecognizer(listOf(intent), Fixtures.global).recognize(text, context)
        }

        // A slot that was not said is skipped and asked for, so any words after the verb were a place in some book.
        assertEquals(listOf("work"), read("~open את {work} {place}", "תפתח את הדלת").single().missing)
        assertTrue(read("~open את {work!} {place}", "תפתח את הדלת").isEmpty())
        val said = read("~open את {work!} {place}", "תפתח את התניא פרק א").single()
        assertEquals("tanya", render(said.params.getValue("work")))
        assertEquals("פרק א", render(said.params.getValue("place")))

        // The words of a rule are the same.
        assertEquals(1, read("~open את {place} (ב|עם) <library>", "תפתח את הדלת").size)
        assertTrue(read("~open את {place} (ב|עם) <library!>", "תפתח את הדלת").isEmpty())
        assertEquals(1, read("~open את {place} (ב|עם) <library!>", "תפתח את הדלת בפרדס").size)
        assertTrue(read("~open את [{place}] <in_library!>", "תפתח את פרדס").isEmpty(), "nor is its preposition skipped")
        assertEquals(1, read("~open את [{place}] <in_library!>", "תפתח את הדלת בפרדס").size)
    }

    @Test
    fun `an integer slot reads a number or an ordinal`() {
        val monthly = IntentSpec(
            "reminders.monthly",
            sentences = listOf("~remind [<me>] (כל|בכל) {day} (לחודש|בחודש) [ש]{text}"),
            slots = mapOf(
                "day" to SlotSpec(SlotType.INTEGER, true, null, TimePreference.FUTURE),
                "text" to SlotSpec(SlotType.TEXT, true, null, TimePreference.FUTURE),
            ),
        )
        val withMonthly = RuleRecognizer(Fixtures.intents + monthly, Fixtures.global)
        val days = mapOf(
            "תזכיר לי כל 10 לחודש לשלם ועד בית" to "10",
            "תזכיר לי בכל עשירי לחודש לשלם ועד בית" to "10",
            "תזכירי לי כל ראשון לחודש לשלם שכירות" to "1",
            "תזכיר לי בכל העשרים בחודש להעביר משכורת" to "20",
        )
        for ((text, day) in days) {
            val top = withMonthly.recognize(text, context).first()
            assertEquals("reminders.monthly", top.toolId, text)
            assertEquals(day, render(top.params.getValue("day")), text)
        }
    }

    @Test
    fun `free text keeps what was said and entities are normalized`() {
        val top = recognizer.recognize("תוסיף חָלָב לרשימת הַקְּנִיּוֹת", context).first()
        assertEquals("lists.add", top.toolId)
        val item = top.params.getValue("item") as SlotValue.Text
        assertEquals("חָלָב", item.value)
        assertEquals("חָלָב", item.raw)
        val list = top.params.getValue("list") as SlotValue.Entity
        assertEquals(SlotType.LIST, list.type)
        assertEquals("הקניות", list.query)
        assertEquals("הַקְּנִיּוֹת", list.raw)
    }

    /** "ברק" is a word, although "רק" is a filler and ב a proclitic: a place that ends with it is no worse than another. */
    @Test
    fun `a filler inside a word does not cost a place its score`() {
        val withFiller = recognizer.recognize("איך מגיעים לבני ברק", Fixtures.context).first()
        val without = recognizer.recognize("איך מגיעים לבאר שבע", Fixtures.context).first()
        assertEquals("navigate.to", withFiller.toolId)
        assertEquals("בני ברק", (withFiller.params.getValue("destination") as SlotValue.Entity).query)
        assertEquals(without.score, withFiller.score, 0.0001)
    }

    @Test
    fun `ranks best first and honors maxResults`() {
        val all = recognizer.recognize("תפתח את הגדרות הוויפי", context.copy(maxResults = 5))
        assertTrue(all.size >= 2, "expected several readings: $all")
        assertEquals("settings.open", all.first().toolId)
        assertTrue(all.zipWithNext().all { (a, b) -> a.score >= b.score })
        assertEquals(1, recognizer.recognize("תפתח את הגדרות הוויפי", context.copy(maxResults = 1)).size)
        assertTrue(all.all { it.score >= NluConfig().minScore })
    }

    @Test
    fun `a skipped part that carries a value is not understood, and the reading is not run`() {
        val top = recognizer.recognize("תדליק את הפנס לחמש דקות", context).first()
        assertEquals("torch.set", top.toolId)
        assertEquals(listOf("לחמש דקות"), top.unparsed)
        assertFalse(NluConfig().isClearWinner(top.copy(score = 1.0), null))
        // A skipped word with no value, or one that says nothing new, is not a part left out.
        assertEquals(emptyList<String>(), recognizer.recognize("תדליק את הפנס", context).first().unparsed)
        assertEquals(emptyList<String>(), recognizer.recognize("תדליק את הפנס עכשיו", context).first().unparsed)
    }

    @Test
    fun `a skipped word that may make it another request is told`() {
        fun strange(text: String) = recognizer.recognize(text, context).first { it.toolId == "torch.set" }.strange
        assertEquals(listOf("בצימר"), strange("תדליק את הפנס בצימר"))
        // The lexicon knows it only as no misspelling of "מטבע".
        assertEquals(listOf("במטבח"), strange("תדליק את הפנס במטבח"))
        assertEquals(listOf("עובד"), strange("הפנס לא עובד"))
        assertEquals(listOf("תבטל"), strange("תבטל את הפנס"))
        assertEquals(emptyList<String>(), strange("תדליק את הפנס"))
        // A word of other requests, which says nothing here.
        assertEquals(emptyList<String>(), strange("תדליק את הפנס השעה"))
    }

    @Test
    fun `days that a tool does not take are told, as one thing however many words say them`() {
        val requests = mapOf(
            "תכוון שעון מעורר לשבע בימים ראשון עד חמישי" to "בימים ראשון עד חמישי",
            "תכוון שעון מעורר לשש וחצי בימי שישי" to "בימי שישי",
            "תעיר אותי כל יום בשבע" to "כל יום",
            "תעיר אותי בשבע כל בוקר" to "כל בוקר",
            "תעיר אותי בשבע מראשון עד חמישי" to "מראשון עד חמישי",
        )
        for ((request, days) in requests) {
            val top = recognizer.recognize(request, context).first()
            assertEquals("alarm.set", top.toolId, request)
            assertEquals(listOf(days), top.unparsed, request)
            assertTrue(top.score >= NluConfig().suggestThreshold, "$request: ${top.score}")
        }
    }

    @Test
    fun `a part of day said at the end of a range is the start's too`() {
        fun range(text: String): Pair<String, String> {
            val top = recognizer.recognize(text, context.copy(kinds = setOf(IntentKind.CONDITION))).first()
            assertEquals("condition.time.between", top.toolId)
            return render(top.params.getValue("from")) to render(top.params.getValue("to"))
        }
        assertEquals("19:00" to "21:00", range("בין שבע לתשע בערב"))
        assertEquals("06:00" to "08:00", range("בין שש לשמונה בבוקר"))
        assertEquals("22:00" to "00:00", range("בין עשר לשתים עשרה בלילה"))
        assertEquals("09:00" to "17:00", range("בין 9 ל-17"))
    }

    @Test
    fun `the end of a range is the first such hour after its start`() {
        fun range(text: String): Pair<String, String> {
            val top = recognizer.recognize(text, context.copy(kinds = setOf(IntentKind.CONDITION))).first()
            return render(top.params.getValue("from")) to render(top.params.getValue("to"))
        }
        assertEquals("23:00" to "07:00", range("בין אחת עשרה בלילה לשבע"))
        assertEquals("23:00" to "07:00", range("בין 23:00 ל-7:00"))
        assertEquals("09:00" to "17:00", range("בין תשע בבוקר לחמש"))
        assertEquals("08:00" to "10:00", range("בין שמונה בבוקר לעשר"))
        assertEquals("00:00" to "06:00", range("בין שתים עשרה בלילה לשש"))
    }

    @Test
    fun `filters by kind`() {
        val queries = recognizer.recognize("תדליק את הפנס", context.copy(kinds = setOf(IntentKind.QUERY)))
        assertTrue(queries.none { it.toolId == "torch.set" }, "$queries")
        val triggers = recognizer.recognize("אני מגיע הביתה", context.copy(kinds = setOf(IntentKind.TRIGGER)))
        assertEquals("trigger.location.arrive", triggers.first().toolId)
        assertEquals("home", render(triggers.first().params.getValue("place")))
    }

    @Test
    fun `breaks exact ties by priority, then by the previous tool`() {
        val twins = listOf("x.a", "x.b").map { IntentSpec(it, sentences = listOf("בדיקה אחת שתיים")) }
        val plain = RuleRecognizer(twins, Fixtures.global)
        assertEquals("x.a", plain.recognize("בדיקה אחת שתיים", context).first().toolId)
        assertEquals("x.b", plain.recognize("בדיקה אחת שתיים", context.copy(lastToolId = "x.b")).first().toolId)
        val official = RuleRecognizer(listOf(twins[0], twins[1].copy(priority = 1)), Fixtures.global)
        assertEquals("x.b", official.recognize("בדיקה אחת שתיים", context.copy(lastToolId = "x.a")).first().toolId)
    }

    @Test
    fun `empty and punctuation-only input give nothing`() {
        assertTrue(recognizer.recognize("", context).isEmpty())
        assertTrue(recognizer.recognize("   ", context).isEmpty())
        assertTrue(recognizer.recognize("?!", context).isEmpty())
        assertEquals(null, recognizer.recognizeCompound("", context))
    }

    @Test
    fun `reads text typed on the wrong keyboard layout`() {
        // "fcv pbx" is "כבה פנס" typed with an English layout.
        val top = recognizer.recognize("fcv pbx", context).first()
        assertEquals("torch.set", top.toolId)
        assertEquals("false", render(top.params.getValue("state")))
    }

    @Test
    fun `invalid templates fail in strict mode and are listed otherwise`() {
        val bad =
            IntentSpec(
                "bad.tool",
                sentences = listOf("תפתח (את", "~open {app}"),
                slots = mapOf("app" to SlotSpec(SlotType.APP)),
            )
        val e = assertThrows<TemplateSyntaxException> { RuleRecognizer(listOf(bad), Fixtures.global) }
        assertEquals("bad.tool", e.toolId)
        val lenient = RuleRecognizer(listOf(bad), Fixtures.global, strict = false)
        assertEquals(1, lenient.compileErrors.size)
        assertEquals(1, lenient.templateCount)
        assertNotEquals(null, lenient.recognize("תפתח וייז", context).firstOrNull())
    }

    @Test
    fun `unknown enum list is a compile error`() {
        val bad =
            IntentSpec(
                "x.y",
                sentences = listOf("תדליק {mode}"),
                slots = mapOf("mode" to SlotSpec(SlotType.ENUM, list = "nope")),
            )
        val e = assertThrows<TemplateSyntaxException> { RuleRecognizer(listOf(bad), Fixtures.global) }
        assertTrue(e.message!!.contains("nope"), e.message)
    }

    /** From the owner's use (2026-12-22): "בבא בתרא ל" was not understood, and "בבא בתרא כח" was. */
    @Test
    fun `a letter that is also a proclitic is a number after a name`() {
        val pages = RuleRecognizer(
            listOf(
                IntentSpec(
                    "page.open",
                    sentences = listOf("{book} {page} [עמוד {side}]"),
                    slots = mapOf(
                        "book" to SlotSpec(SlotType.ENUM, required = true, list = "book"),
                        "page" to SlotSpec(SlotType.ENUM, required = true, list = "page"),
                        "side" to SlotSpec(SlotType.ENUM, list = "side"),
                    ),
                    lexicon = Lexicon(
                        lists = mapOf(
                            "book" to
                                listOf(
                                    ListEntry("bava_kamma", listOf("בבא קמא")),
                                    ListEntry("gittin", listOf("גיטין")),
                                ),
                            "page" to listOf(ListEntry("30", listOf("ל")), ListEntry("37", listOf("לז"))),
                            "side" to listOf(ListEntry("b", listOf("ב"))),
                        ),
                    ),
                ),
            ),
            Fixtures.global,
        )
        fun read(text: String) =
            pages.recognize(text, Fixtures.context).firstOrNull()?.params?.mapValues { render(it.value) }
        assertEquals(mapOf("book" to "bava_kamma", "page" to "30"), read("בבא קמא ל"))
        assertEquals(mapOf("book" to "gittin", "page" to "30", "side" to "b"), read("גיטין ל עמוד ב"))
        // Before a word that it belongs to, it is the letter of that word.
        assertEquals(null, read("גיטין ל אמא")?.get("page"))
    }

    companion object {
        private fun p(vararg pairs: Pair<String, String>) = mapOf(*pairs)

        private fun case(text: String, tool: String, params: Map<String, String> = emptyMap()) =
            Arguments.of(text, tool, params)

        @JvmStatic
        fun positives(): Stream<Arguments> = Stream.of(
            // Reminders: date-time first or last, gender forms, fillers.
            case(
                "תזכיר לי מחר בשמונה לקנות חלב",
                "reminders.create",
                p(
                    "when" to "2026-12-17T08:00",
                    "text" to "לקנות חלב",
                ),
            ),
            case(
                "תזכירי לי לקנות חלב מחר בשמונה",
                "reminders.create",
                p(
                    "when" to "2026-12-17T08:00",
                    "text" to "לקנות חלב",
                ),
            ),
            case("תזכירו לנו בעוד שעתיים להוציא את הכביסה", "reminders.create", p("when" to "2026-12-16T16:00")),
            case(
                "בבקשה תזכיר לי בשמונה בערב להתקשר לסבתא",
                "reminders.create",
                p(
                    "when" to "2026-12-16T20:00",
                    "text" to "להתקשר לסבתא",
                ),
            ),
            case(
                "תקבע לי תזכורת ליום שישי בעשר על ארוחת ערב",
                "reminders.create",
                p(
                    "when" to "2026-12-18T10:00",
                    "text" to "ארוחת ערב",
                ),
            ),
            // Alarm: morning preference.
            case("תעיר אותי מחר בשש וחצי", "alarm.set", p("time" to "06:30")),
            case("תכווני שעון מעורר לשבע ורבע", "alarm.set", p("time" to "07:15")),
            case("הער אותי ב-5:45", "alarm.set", p("time" to "05:45")),
            // Timer: number words, digits, "count".
            case("תכוון טיימר לעשר דקות", "timer.set", p("duration" to "600")),
            case("טיימר של רבע שעה", "timer.set", p("duration" to "900")),
            case("תשים טיימר ל-3 דקות", "timer.set", p("duration" to "180")),
            case("תספרי שעה וחצי", "timer.set", p("duration" to "5400")),
            // Torch: gender, missing space, ASR stutter, fillers, leading ו.
            case("תדליק את הפנס", "torch.set", p("state" to "true")),
            case("תדליקי את הפנס", "torch.set", p("state" to "true")),
            case("הדליקו פנס", "torch.set", p("state" to "true")),
            case("תכבה אתהפנס", "torch.set", p("state" to "false")),
            case("תכבה תכבה את הפנס", "torch.set", p("state" to "false")),
            case("אפשר להדליק את הפנס בבקשה?", "torch.set", p("state" to "true")),
            case("ותדליק את הפנס", "torch.set", p("state" to "true")),
            case("הפנס דלוק", "torch.set", p("state" to "true")),
            // Notes.
            case("תרשום לי פתק שהחניה בקומה 3", "notes.create", p("text" to "החניה בקומה 3")),
            case("תזכרי שהמפתח אצל השכנה", "notes.create", p("text" to "המפתח אצל השכנה")),
            // Lists: split prefixes ("לרשימת"), "ל" said apart ("ל רשימת"), pack rule.
            case("תוסיף חלב לרשימת הקניות", "lists.add", p("item" to "חלב", "list" to "הקניות")),
            case("תוסיפי ביצים ל רשימת הקניות", "lists.add", p("item" to "ביצים", "list" to "הקניות")),
            case("תוסיף לחם לקניות", "lists.add", p("item" to "לחם", "list" to "קניות")),
            case("תשים עגבניות ברשימת הקניות", "lists.add", p("item" to "עגבניות", "list" to "הקניות")),
            case("מה יש ברשימת הקניות", "lists.show", p("list" to "הקניות")),
            case("תראי לי את רשימת המטלות", "lists.show", p("list" to "המטלות")),
            // Navigation, calls, apps: entities.
            case("תנווט לדיזנגוף סנטר", "navigate.to", p("destination" to "דיזנגוף סנטר")),
            case("תנוט לתל אביב", "navigate.to", p("destination" to "תל אביב")),
            case("איך מגיעים לקניון עזריאלי", "navigate.to", p("destination" to "קניון עזריאלי")),
            case("תתקשר לאמא", "phone.call", p("contact" to "אמא")),
            case("תתקשרי ל דני כהן", "phone.call", p("contact" to "דני כהן")),
            case("התקשר אל הבוס", "phone.call", p("contact" to "הבוס")),
            case("תפתח את וייז", "apps.open", p("app" to "וייז")),
            case("פתחי את האפליקציה של הבנק", "apps.open"),
            // Calculations and queries.
            case("כמה זה 15 אחוז מ-320", "calc.percent", p("percent" to "15", "of" to "320")),
            case("עשרים אחוז מתוך שלוש מאות", "calc.percent", p("percent" to "20", "of" to "300")),
            case("כמה זה שלוש ועוד ארבע", "calc.evaluate", p("expression" to "שלוש ועוד ארבע")),
            case("מה התאריך העברי היום", "hebcal.today"),
            case("כמה סוללה נשארה", "battery.status"),
            case("מה מצב הסוללה", "battery.status"),
            // Typed enum and number slots.
            case("תשים את הווליום על 40", "volume.set", p("level" to "40")),
            case("עוצמת השמע לשלושים אחוז", "volume.set", p("level" to "30")),
            case("תדליק את הוויפי", "settings.open", p("setting" to "wifi")),
            case("תפתחי הגדרות בלוטוס", "settings.open", p("setting" to "bluetooth")),
            case("תכבה את הבלוטות'", "settings.open", p("setting" to "bluetooth")),
            // Search.
            case("תחפש בגוגל מתכון לעוגת גבינה", "web.search", p("query" to "מתכון לעוגת גבינה")),
            case("תחפשי לי מזג אוויר באינטרנט", "web.search", p("query" to "מזג אוויר")),
        )

        @JvmStatic
        fun negatives(): Stream<Arguments> = Stream.of(
            Arguments.of("מה מזג האוויר מחר", null),
            Arguments.of("ספר לי בדיחה", null),
            Arguments.of("שלום", null),
            Arguments.of("בית", null),
            Arguments.of("אני אוהב פיצה", null),
            Arguments.of("מי ניצח במשחק אתמול", null),
            Arguments.of("תתקשר ל-0541234567", "phone.call"),
            Arguments.of("תתקשר למאה ואחת", "phone.call"),
            Arguments.of("מה המספר של דני", "lists.show"),
            Arguments.of("תוריד את האפליקציה של הבנק", "lists.add"),
            Arguments.of("הפנס של האופניים נשבר", "torch.set"),
            Arguments.of("כמה עולה כרטיס לסרט", "battery.status"),
        )

        /** A slot value as a plain string, for table-driven assertions. */
        fun render(v: SlotValue): String = when (v) {
            is SlotValue.Text -> v.value

            is SlotValue.Entity -> v.query

            is SlotValue.Number -> if (v.value ==
                Math.floor(v.value)
            ) {
                v.value.toLong().toString()
            } else {
                v.value.toString()
            }

            is SlotValue.Duration -> v.seconds.toString()

            is SlotValue.Time -> v.time.toString()

            is SlotValue.Date -> v.date.toString()

            is SlotValue.DateTime -> v.dateTime.toString()

            is SlotValue.Weekdays -> v.days.sorted().joinToString(",")

            is SlotValue.Bool -> v.value.toString()

            is SlotValue.Enum -> v.id
        }
    }
}
