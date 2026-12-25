package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.RuleRecognizerTest.Companion.render
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

/**
 * Where the name of a place ends, and where a trip starts: "ליבנה מאשקלון" goes to "יבנה" from "אשקלון"
 * (docs/nlu/stage1-rules.md §3). The places that are known are the real ones, of nlu-data/he/places.yaml.
 */
class TripPlacesTest {
    private fun place(required: Boolean = true, asked: Boolean = true) =
        SlotSpec(SlotType.PLACE, required = required, asked = asked)

    private val places = LexiconLists.places
    private val saved = SlotSpec(SlotType.ENUM, required = true, list = "places", asked = false)
    private val line = SlotSpec(SlotType.INTEGER, required = true)

    /** Rides, as a pack of a transit app has them. */
    private val trips = listOf(
        IntentSpec(
            "ride.from",
            sentences = listOf(
                "[מתי] [יש] (אוטובוס|רכבת) (מ{origin} ל{destination}|ל{destination} מ{origin}) [{when}]",
                "איך מגיעים (מ{origin} ל{destination}|ל{destination} מ{origin}) (באוטובוס|ברכבת)",
            ),
            slots = mapOf(
                "origin" to place(),
                "destination" to place(),
                "when" to SlotSpec(SlotType.DATETIME, required = false, prefer = TimePreference.DAYTIME),
            ),
        ),
        IntentSpec(
            "ride.to",
            sentences = listOf(
                "[מתי] [יש] (אוטובוס|רכבת) ל{destination}",
                "איך מגיעים ל{destination} (באוטובוס|ברכבת)",
            ),
            slots = mapOf("destination" to place()),
        ),
        IntentSpec(
            "ride.saved",
            sentences = listOf("[מתי] [יש] (אוטובוס|רכבת) [מ{origin}] {place} [מ{origin}]"),
            slots = mapOf("place" to saved, "origin" to place(required = false)),
            lexicon = places,
        ),
        IntentSpec(
            "ride.stop",
            sentences = listOf("קו {line} מ{stop}"),
            slots = mapOf("line" to line, "stop" to place()),
        ),
        IntentSpec("ride.line", sentences = listOf("קו {line}"), slots = mapOf("line" to line)),
    )
    private val rides = RuleRecognizer(Fixtures.intents + trips, Fixtures.global)

    /** Without the tools that take a start, as in a pack that has only where to go. */
    private val onlyTo = RuleRecognizer(Fixtures.intents + trips.first { it.toolId == "ride.to" }, Fixtures.global)

    private fun readings(text: String, recognizer: RuleRecognizer = rides) =
        recognizer.recognize(text, Fixtures.context.copy(maxResults = 10))

    private fun Interpretation.said(slot: String) = params[slot]?.let(::render)

    @ParameterizedTest
    @CsvSource(
        "אשקלון, יבנה",
        "תל אביב, באר שבע",
        "ראשון לציון, קריית מלאכי",
        "קריית מלאכי, ראשון לציון",
        "מאה שערים, רמות מנשה",
        "מודיעין, מעלה אדומים",
        "חיפה, גן הדקל",
        "רחוב הדקל 5, קניון הזהב",
        "התחנה המרכזית, רחוב הרצל 8",
        "הרצל 15, בן יהודה 12",
    )
    fun `a trip is said in both orders`(origin: String, destination: String) {
        for (text in listOf("רכבת מ$origin ל$destination", "רכבת ל$destination מ$origin")) {
            val trip = readings(text).first()
            assertEquals("ride.from", trip.toolId, text)
            assertEquals(origin, trip.said("origin"), text)
            assertEquals(destination, trip.said("destination"), text)
            assertTrue(trip.score >= NluConfig().executeThreshold, "$text ${trip.score}")
        }
        val how = readings("איך מגיעים ל$destination מ$origin באוטובוס").first()
        assertEquals(listOf(origin, destination), listOf(how.said("origin"), how.said("destination")))
    }

    @Test
    fun `an hour after a trip said the other way around is its hour`() {
        for ((said, hour) in listOf("מחר בשמונה בבוקר" to "08:00", "בשמונה בערב" to "20:00", "ב-18:30" to "18:30")) {
            val trip = readings("רכבת ליבנה מאשקלון $said").first()
            assertEquals("ride.from", trip.toolId, said)
            assertEquals("אשקלון", trip.said("origin"), said)
            assertEquals(hour, trip.said("when")?.takeLast(5), said)
        }
    }

    @Test
    fun `a number after a street is a house, and after a place that is known it is an hour`() {
        for (street in listOf("רחוב הרצל 8", "שדרות דוד המלך 5", "ז׳בוטינסקי 7", "בן יהודה 12", "הנביאים 40")) {
            val trip = readings("אוטובוס מאשקלון ל$street").first()
            assertEquals(street, trip.said("destination"))
            assertEquals(null, trip.said("when"), street)
            val timed = readings("אוטובוס מאשקלון ל$street בתשע").first()
            assertEquals(listOf(street, "09:00"), listOf(timed.said("destination"), timed.said("when")?.takeLast(5)))
        }
        for (place in listOf("ירושלים", "באר שבע", "תחנה המרכזית", "בית הספר", "קניון בתל אביב")) {
            val trip = readings("אוטובוס מאשקלון ל$place 8").first()
            assertEquals(listOf(place, "08:00"), listOf(trip.said("destination"), trip.said("when")?.takeLast(5)))
        }
        // With the part of the day or the minutes it is an hour after a street too.
        for ((said, hour) in listOf("8 בערב" to "20:00", "שמונה וחצי" to "08:30")) {
            val trip = readings("אוטובוס מאשקלון לרחוב הרצל $said").first()
            assertEquals("רחוב הרצל", trip.said("destination"), said)
            assertEquals(hour, trip.said("when")?.takeLast(5), said)
        }
    }

    @Test
    fun `the number of a street is no hour in the text of a reminder`() {
        fun remind(text: String) = readings(text).first { it.toolId == "reminders.create" }
        assertEquals(null, remind("תזכיר לי לאסוף חבילה מרחוב הרצל 8").said("when"))
        val timed = remind("תזכיר לי לאסוף חבילה מרחוב הרצל 8 בתשע")
        assertEquals("לאסוף חבילה מרחוב הרצל 8", timed.said("text"))
    }

    @Test
    fun `words that tell of the trip are in no name of a place`() {
        assertEquals("אשקלון", readings("רכבת ליבנה מאשקלון כדי להספיק").first().said("origin"))
        assertEquals("יבנה", readings("רכבת ליבנה מאשקלון כי מאוחר").first().said("destination"))
        assertEquals("אשקלון", readings("רכבת ליבנה מאשקלון כי מאוחר").first().said("origin"))
        for (reading in readings("אנחנו שלושה חברים וצריכים להגיע לגן הדקל מאשקלון אוטובוס")) {
            assertTrue(reading.said("destination")?.contains("להגיע") != true, "$reading")
            // The request says where the trip starts, so no other words are the start.
            assertTrue(reading.said("origin") in setOf(null, "אשקלון"), "$reading")
        }
        // Also after "and": the lattice does not know "צריך", and keeps "וצריך" as one word.
        for (reading in readings("רכבת מאשקלון וצריך להגיע ליבנה")) {
            assertTrue(reading.said("origin") in setOf(null, "אשקלון"), "$reading")
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            // A word of the name starts with the letter of where to go, or is a verb, a word of an hour or of a doctor.
            "בנק לאומי", "רמי לוי", "מחלף לטרון", "תחנת הדלק", "אושר עד", "גן סאקר",
            // No ה after the מ, so only the list tells that a trip starts there.
            "קבר רחל", "מערת המכפלה", "נחל עמוד", "סבתא", "אמא", "שופרסל",
        ],
    )
    fun `a well known name is where a trip goes, and where it starts, in both orders`(name: String) {
        assertEquals(name, readings("אוטובוס ל$name").first().said("destination"))
        for (text in listOf("אוטובוס מ$name לחיפה", "אוטובוס לחיפה מ$name")) {
            val ride = readings(text).first()
            assertEquals("ride.from", ride.toolId, text)
            assertEquals(listOf(name, "חיפה"), listOf(ride.said("origin"), ride.said("destination")), text)
        }
    }

    @Test
    fun `a stop is named after the word that says it is one, also in a name that is known`() {
        val stops = IntentSpec(
            "stop.times",
            sentences = listOf("(אוטובוס|רכבת) [ב|ל|מ] (תחנה|תחנת) {stop}"),
            slots = mapOf("stop" to place()),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + trips + stops, Fixtures.global)
        for ((text, stop) in listOf("אוטובוס בתחנה המרכזית" to "המרכזית", "אוטובוס בתחנת הדלק" to "הדלק")) {
            val times = readings(text, recognizer).first()
            assertEquals("stop.times", times.toolId, text)
            assertEquals(stop, times.said("stop"), text)
        }
        // Where to go is the whole name, for no word of that sentence starts it.
        val ride = readings("אוטובוס לתחנה המרכזית", recognizer).first { it.toolId == "ride.to" }
        assertEquals("תחנה המרכזית", ride.said("destination"))
        // "לחיפה" is where to go, and the name of no stop.
        for (reading in readings("אוטובוס מתחנת הרכבת לחיפה", recognizer)) {
            assertTrue(reading.said("stop")?.startsWith("ל") != true, "$reading")
        }
    }

    @Test
    fun `how to go is no part of the place, and which of them is`() {
        for (way in listOf("הכי מהר", "הכי קצרה", "הכי")) {
            assertEquals("חיפה", readings("רכבת לחיפה $way").first().said("destination"), way)
        }
        for (place in listOf("תחנת הדלק הכי קרובה", "בית הקפה הכי טוב")) {
            assertEquals(place, readings("אוטובוס ל$place").first().said("destination"))
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "קריית מלאכי", "ירושלים מלחה", "רמות מנשה", "מאה שערים", "מעלה אדומים", "מודיעין", "מרכז השמונה", "מלחה",
            "פתח תקווה", "כיכר השבת", "כפר כמה", "בית מאיר", "שוק מחנה יהודה",
        ],
    )
    fun `a name that has a word with the letter of from in it stays whole`(name: String) {
        val ride = readings("אוטובוס ל$name").first()
        assertEquals("ride.to", ride.toolId, name)
        assertEquals(name, ride.said("destination"))
        assertEquals(name, readings("תנווט ל$name").first { it.toolId == "navigate.to" }.said("destination"))
    }

    /** From the owner's use (2026-12-23): "אוטובוס לאה…" went to the rest of the street's name. */
    @ParameterizedTest
    @ValueSource(strings = ["לאה גולדברג 5", "לוד", "להבים"])
    fun `a name that starts with the letter of to is said with that letter once`(name: String) {
        for (text in listOf("אוטובוס $name", "אוטובוס ל$name")) {
            val trip = readings(text, onlyTo).first()
            assertEquals("ride.to", trip.toolId, text)
            assertEquals(name, trip.said("destination"), text)
            assertTrue(trip.score >= NluConfig().executeThreshold, "$text ${trip.score}")
        }
        // A known word after the letter is what is meant, and not a name that starts with it.
        assertEquals("מסעדה", readings("אוטובוס למסעדה", onlyTo).first().said("destination"))
    }

    @Test
    fun `a text does not start inside the name of a place`() {
        val books = RuleRecognizer(
            listOf(
                IntentSpec(
                    "book.open",
                    sentences = listOf("פרדס {source}"),
                    slots = mapOf("source" to SlotSpec(SlotType.TEXT, required = true)),
                ),
            ),
            Fixtures.global,
        )
        assertEquals("ספר הכוזרי", readings("פרדס ספר הכוזרי", books).first().said("source"))
        assertTrue(readings("פרדס חנה", books).none { it.said("source") != null })
    }

    @Test
    fun `how fast and when are no start of a trip`() {
        for (text in listOf("אוטובוס הביתה מהר", "אוטובוס ליבנה מהר", "רכבת ליבנה מהבוקר", "רכבת ליבנה מהיום")) {
            assertEquals(null, readings(text).first().said("origin"), text)
            val rest = text.substringAfterLast(" מ")
            for (reading in readings(text)) assertTrue(reading.said("origin") != rest, "$text $reading")
        }
    }

    @Test
    fun `a word that people say as it is does not start a trip`() {
        // "מרכזית" is not from "רכזית", but "מקניון הזהב" is from "קניון הזהב".
        assertTrue(readings("קו 14 מרכזית").none { it.said("stop") == "רכזית" })
        assertEquals("קניון הזהב", readings("קו 25 מקניון הזהב").first { it.toolId == "ride.stop" }.said("stop"))
        assertEquals("אשקלון", readings("קו 25 מאשקלון").first { it.toolId == "ride.stop" }.said("stop"))
    }

    @Test
    fun `where a trip starts is no place to go to`() {
        for (text in listOf("איך מגיעים מחיפה", "איך מגיעים מתל אביב", "איך מגיעים מהבית")) {
            for (reading in readings(text)) assertEquals(null, reading.said("destination"), "$text ${reading.toolId}")
        }
    }

    @Test
    fun `a trip with no letter before its start needs a place that is known`() {
        val bare = readings("רכבת תל אביב לחיפה").first { it.toolId == "ride.from" }
        assertEquals(listOf("תל אביב", "חיפה"), listOf(bare.said("origin"), bare.said("destination")))
        assertTrue(bare.score < NluConfig().executeThreshold, "asked about, for its letter is missing: ${bare.score}")
        for (text in listOf("כרטיס רכבת לחיפה", "רכבת מהירה לחיפה", "אוטובוס בזול לחיפה")) {
            for (reading in readings(text)) assertEquals(null, reading.said("origin"), "$text $reading")
        }
        assertEquals("חיפה", readings("כרטיס רכבת לחיפה").first { it.toolId == "ride.to" }.said("destination"))
    }

    @Test
    fun `here is the name of no place`() {
        for (text in listOf("רכבת לכאן", "רכבת לפה", "רכבת ליבנה מפה", "רכבת ליבנה מכאן", "רכבת מכאן ליבנה")) {
            for (reading in readings(text)) {
                val said = listOf("origin", "destination").mapNotNull { reading.said(it) }
                assertTrue(said.none { "כאן" in it || "פה" in it }, "$text $reading")
            }
        }
    }

    @Test
    fun `the direction of a place is the place`() {
        assertEquals("ירושלים", readings("רכבת לכיוון ירושלים").first().said("destination"))
        val trip = readings("רכבת מאשקלון לכיוון באר שבע").first()
        assertEquals(listOf("אשקלון", "באר שבע"), listOf(trip.said("origin"), trip.said("destination")))
        assertEquals("קריית מלאכי", readings("רכבת לכיוון קריית מלאכי").first().said("destination"))
    }

    @Test
    fun `a verb of going is no destination`() {
        // "להגיע" has the letter of a destination, and so does "לעלות", which the words of the trip outweigh.
        val coast = readings("אני באשקלון ורוצה להגיע ליבנה, מתי יש אוטובוס")
        assertTrue(coast.none { it.said("destination")?.startsWith("הגיע") == true }, "$coast")
        assertEquals("חיפה", readings("מתי הרכבת לחיפה יוצאת").first().said("destination"))
        for (text in listOf("לעלות על רכבת מאשקלון לכיוון יבנה", "אני רוצה לעלות על רכבת מאשקלון ליבנה")) {
            val trip = readings(text).first()
            assertEquals("ride.from", trip.toolId, text)
            assertEquals(listOf("אשקלון", "יבנה"), listOf(trip.said("origin"), trip.said("destination")), text)
        }
    }

    @Test
    fun `a value of a list does not cut a name that is known`() {
        // "למשרד" alone is work.
        assertEquals("work", readings("אוטובוס למשרד").first { it.toolId == "ride.saved" }.said("place"))
        assertTrue(readings("אוטובוס למשרד הפנים").none { it.said("place") != null })
        assertEquals("משרד הפנים", readings("אוטובוס למשרד הפנים").first().said("destination"))
    }

    @Test
    fun `a start that no sentence of the tool takes is told, and asked about`() {
        for ((text, start) in listOf(
            "אוטובוס ליבנה מאשקלון" to "מאשקלון",
            "אוטובוס לחיפה מתל אביב" to "מתל אביב",
        )) {
            val ride = readings(text, onlyTo).first { it.toolId == "ride.to" }
            assertEquals(listOf(start), ride.unparsed, text)
            assertTrue(ride.score < NluConfig().executeThreshold, "$text ${ride.score}")
        }
        val whole = readings("אוטובוס לקריית מלאכי", onlyTo).first { it.toolId == "ride.to" }
        assertEquals(emptyList<String>(), whole.unparsed)
    }

    @Test
    fun `a trip home may start anywhere, and a start alone is no trip home`() {
        for (text in listOf("אוטובוס הביתה מאשקלון", "אוטובוס מאשקלון הביתה")) {
            val home = readings(text).first()
            assertEquals("ride.saved", home.toolId, text)
            assertEquals(listOf("home", "אשקלון"), listOf(home.said("place"), home.said("origin")), text)
        }
        // Only the request can say that it is home: the tool has no question for it.
        val start = readings("רכבת מאשקלון").first { it.toolId == "ride.from" }
        val home = readings("רכבת מאשקלון").firstOrNull { it.toolId == "ride.saved" }
        assertTrue(home == null || home.score < start.score, "${home?.score} ${start.score}")
    }

    @Test
    fun `a start that the tool can do without is read only after its letter`() {
        for (reading in readings("אוטובוס בזול הביתה").filter { it.toolId == "ride.saved" }) {
            assertEquals(null, reading.said("origin"), "$reading")
        }
    }

    private object LexiconLists {
        val places = Lexicon(
            lists = mapOf(
                "places" to listOf(
                    ListEntry("home", listOf("הביתה", "לבית")),
                    ListEntry("work", listOf("לעבודה", "למשרד")),
                ),
            ),
        )
    }
}
