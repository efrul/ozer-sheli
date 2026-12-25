package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaceNamesTest {
    private val names = PlaceNames(
        setOf("אשקלון", "יבנה", "תל אביב", "ראשון", "ראשון לציון", "באר שבע", "קריית מלאכי", "מלחה", "מאה שערים"),
    )

    private fun keys(text: String) = text.split(' ').map { HebrewNormalizer.key(it) }

    /** The words of [text] that say where a trip starts. */
    private fun origins(text: String, places: PlaceNames = names) =
        text.split(' ').filterIndexed { i, _ -> places.startsOrigin(keys(text), i) }

    @Test
    fun `a known place after a letter is where a trip starts`() {
        assertEquals(listOf("מאשקלון"), origins("ליבנה מאשקלון"))
        assertEquals(listOf("מתל"), origins("לבאר שבע מתל אביב"))
        assertEquals(listOf("מראשון"), origins("מראשון לציון ליבנה"))
        assertEquals(2, names.placeAfterFrom(keys("ליבנה מתל אביב"), 1))
        assertEquals(0, names.placeAfterFrom(keys("ליבנה מחדרה"), 1))
    }

    @Test
    fun `a name that has the letter itself does not say where a trip starts`() {
        for (text in listOf("לקריית מלאכי", "לירושלים מלחה", "לקניון מלחה", "למאה שערים", "מלחה", "לרמת מוצא")) {
            assertEquals(emptyList<String>(), origins(text), text)
        }
        assertEquals(listOf("ממלחה"), origins("ליבנה ממלחה"))
        assertEquals(listOf("ממאה"), origins("ליבנה ממאה שערים"))
        assertEquals(listOf("מקריית"), origins("ליבנה מקריית מלאכי"))
    }

    @Test
    fun `here, the, and a word that a name goes on after say it for a place that is not known`() {
        for ((text, origin) in listOf(
            "ליבנה מכאן" to "מכאן",
            "ליבנה מהתחנה" to "מהתחנה",
            "ליבנה מהבית" to "מהבית",
            "ליבנה מרחוב הדקל" to "מרחוב",
            "ליבנה מקניון הדקל" to "מקניון",
            "ליבנה מ שכונת הדקל" to "מ",
        )) {
            assertEquals(listOf(origin), origins(text), text)
        }
        // Without the name after it, "מרכז" is a word of its own.
        assertEquals(emptyList<String>(), origins("יבנה מרכז"))
    }

    @Test
    fun `here is told after a letter too, and the map is not here`() {
        assertTrue(listOf("כאן", "פה", "לכאן", "מפה", "ומכאן").all(names::isHere))
        assertFalse(listOf("המפה", "קפה", "יפה", "לכאורה").any(names::isHere))
    }

    @Test
    fun `when, how fast and a number do not say where a trip starts`() {
        for (text in listOf("ליבנה מהר", "ליבנה מהבוקר", "ליבנה מהיום", "ליבנה משמונה", "ליבנה מ 8", "ליבנה מראשונה")) {
            assertEquals(emptyList<String>(), origins(text), text)
        }
    }

    @Test
    fun `a known name is told from the words around it`() {
        assertTrue(names.isInName(keys("לבאר שבע"), 0) && names.isInName(keys("לבאר שבע"), 1))
        assertTrue(names.goesOn(keys("מראשון לציון ליבנה"), 1))
        assertFalse(names.goesOn(keys("מראשון ליבנה"), 1))
        assertFalse(names.isInName(keys("ליבנה מאשקלון"), 0))
    }

    @Test
    fun `a place after another one is where the trip goes`() {
        assertTrue(names.startsDestination(keys("מתל אביב ליבנה"), 2))
        assertTrue(names.startsDestination(keys("אשקלון ליבנה"), 1))
        // "לציון" is of the name before it, and "הכניסה" is no place that is known.
        assertFalse(names.startsDestination(keys("מראשון לציון"), 1))
        assertFalse(names.startsDestination(keys("מהכניסה ליבנה"), 1))
    }

    @Test
    fun `a name is found at the start and at the end of words`() {
        assertTrue(names.mayStart(keys("תל אביב מחר")))
        assertFalse(names.mayStart(keys("אביב תל")) || names.mayStart(keys("העיר יבנה")))
        assertTrue(names.endWithName(keys("יבנה")) && names.endWithName(keys("הקניון בתל אביב")))
        assertFalse(names.endWithName(keys("יבנה מזרח")) || names.endWithName(keys("בן יהודה")))
    }

    @Test
    fun `a trip may start without a letter at a name, or at a word that one goes on after`() {
        assertTrue(names.mayStart(keys("תל אביב חיפה")) && names.mayStart(keys("תחנת הרכבת")))
        assertTrue(names.mayStart(keys("קניון הדקל לחיפה")))
        assertFalse(names.mayStart(keys("כרטיס רכבת")) || names.mayStart(keys("תל")) || names.mayStart(emptyList()))
    }

    @Test
    fun `a name of several words is known as a whole, also when a letter takes its ה`() {
        val names = PlaceNames(setOf("התחנה המרכזית", "אושר עד", "יבנה"))
        for (name in listOf("אושר עד", "התחנה המרכזית", "תחנה המרכזית")) {
            assertTrue(names.isLongName(keys(name)), name)
        }
        for (other in listOf("אושר", "יבנה", "המרכזית", "אושר עד תשע", "תחנה מרכזית")) {
            assertFalse(names.isLongName(keys(other)), other)
        }
        assertTrue(names.isInName(keys("לתחנה המרכזית"), 1))
    }

    @Test
    fun `a known place after the letter of where to go is no name`() {
        assertTrue(names.isToPlace(keys("אוטובוס ליבנה"), 1) && names.isToPlace(keys("לתל אביב"), 0))
        // "לציון" goes on with "ראשון", and "לבנון" and "דקל" are not after a letter.
        assertFalse(names.isToPlace(keys("ראשון לציון"), 1) || names.isToPlace(keys("לקניון"), 0))
        val both = PlaceNames(setOf("לבנון", "בנון"))
        assertFalse(both.isToPlace(keys("לבנון"), 0))
    }

    @Test
    fun `the places of the lexicon`() {
        val places = PlaceNames(Fixtures.global.places)
        for (name in listOf("יבנה", "קריית מלאכי", "רמות מנשה", "מאה שערים", "מעלה אדומים", "מודיעין", "בית מאיר")) {
            assertEquals(emptyList<String>(), origins("ל$name", places), name)
        }
        for (from in listOf("מאשקלון", "מתל", "ממודיעין", "ממעלה", "מגילה", "מהכותל", "ממשרד")) {
            val rest = mapOf("מתל" to " אביב", "ממעלה" to " אדומים", "ממשרד" to " הפנים")[from].orEmpty()
            assertEquals(listOf(from), origins("ליבנה $from$rest", places), from)
        }
    }

    @Test
    fun `without names only here, the and such words tell`() {
        assertEquals(emptyList<String>(), origins("ליבנה מאשקלון", PlaceNames.NONE))
        assertEquals(listOf("מהבית"), origins("ליבנה מהבית", PlaceNames.NONE))
    }
}
