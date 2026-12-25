package io.github.efrul.ozersheli.nlu.lattice

import io.github.efrul.ozersheli.nlu.match.PlaceNames
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LatticeTest {
    private fun keys(vararg w: String) = w.mapTo(HashSet()) { HebrewNormalizer.key(it) }

    private val vocabulary = Vocabulary(
        words = keys("רשימת", "לרשימת", "קניות", "פנס", "את", "וויז", "בבקשה", "תאריך", "עוצמה"),
        verbForms = keys("תדליק", "הדלק", "התקשר", "תתקשר", "תכבה", "תעלו"),
        traps = keys("בית", "מספר"),
    )
    private val fillers = listOf(
        FillerPhrase(listOf("בבקשה"), lastIsProclitic = false, global = true, scopes = IntArray(0)),
        FillerPhrase(listOf("אני", "רוצה", "ש"), lastIsProclitic = true, global = true, scopes = IntArray(0)),
        FillerPhrase(listOf("נו", "כבר"), lastIsProclitic = false, global = false, scopes = intArrayOf(2)),
    )
    private val builder = LatticeBuilder(vocabulary, fillers)

    private fun units(text: String) = builder.build(text).unitsFrom.flatMap { it }

    private fun words(text: String) = units(text).filter { it.kind == UnitKind.WORD }.map { it.text }

    @Test
    fun `splits proclitics when the stem is known`() {
        val u = units("ולרשימת")
        assertTrue(u.any { it.kind == UnitKind.WORD && it.text == "רשימת" && !it.surface })
        assertTrue(u.any { it.kind == UnitKind.PROCLITIC && it.text == "ו" && !it.weak })
        assertTrue(u.any { it.kind == UnitKind.PROCLITIC && it.text == "ל" && !it.weak })
        assertTrue("פנס" in words("הפנס"))
        assertTrue("וויז" in words("בוויז"))
    }

    @Test
    fun `unknown stems get weak proclitics only`() {
        val u = units("לאמא")
        assertFalse(u.any { it.kind == UnitKind.WORD && it.text == "אמא" })
        assertTrue(u.any { it.kind == UnitKind.PROCLITIC && it.text == "ל" && it.weak })
    }

    @Test
    fun `never splits traps and verb forms`() {
        assertEquals(listOf("בית"), words("בית"))
        assertEquals(listOf("מספר"), words("מספר"))
        assertTrue(units("הדלק").none { it.kind == UnitKind.PROCLITIC })
        assertTrue(units("התקשר").none { it.kind == UnitKind.PROCLITIC })
    }

    @Test
    fun `a word that is known is split only before a place that is known`() {
        val places = LatticeBuilder(
            Vocabulary(words = keys("למשרד"), verbForms = keys("להגיע"), traps = keys("למעלה")),
            emptyList(),
            PlaceNames(setOf("מעלה אדומים", "משרד הפנים", "הגיע")),
        )

        fun letters(text: String): List<LatticeUnit> {
            val lattice = places.build(text)
            val word = lattice.unitsFrom.take(lattice.boundaryNode(1)).flatMap { it }
            return word.filter { it.kind == UnitKind.PROCLITIC }
        }
        for (text in listOf("למעלה אדומים", "למשרד הפנים")) {
            // Only just before a slot: "למעלה" is still a word.
            assertEquals(listOf("ל" to true), letters(text).map { it.text to it.weak }, text)
        }
        for (text in listOf("למעלה", "למעלה ולמטה", "למשרד", "להגיע")) assertTrue(letters(text).isEmpty(), text)
    }

    @Test
    fun `reads a word with a final letter inside it as the known word beside it`() {
        assertTrue("קניות" in words("רשימת קניןת"))
        assertTrue("עוצמה" in words("עןצמה"))
        assertTrue("פנס" in words("הפנס"))
        // No known word is beside it: the word stays as it was typed.
        assertTrue("כניןת" in words("כניןת"))
        val lattice = builder.build("תדליק קניןת")
        assertEquals("תדליק קניןת", lattice.normalized.original)
        assertEquals("תדליק קניות", lattice.normalized.text)
    }

    @Test
    fun `joins a proclitic said apart with the next word`() {
        val joined = units("ל רשימת").filter { it.join }
        assertEquals(listOf("לרשימת"), joined.map { it.text })
    }

    @Test
    fun `reads two words written together`() {
        val u = units("אתהפנס")
        val first = u.single { it.kind == UnitKind.WORD && it.text == "את" }
        assertTrue(first.penalty > 0.0)
        assertTrue(u.any { it.kind == UnitKind.WORD && it.text == "פנס" })
    }

    @Test
    fun `reads three words written together`() {
        val u = units("תכבהאתהפנס")
        assertTrue(u.single { it.kind == UnitKind.WORD && it.text == "תכבה" }.penalty > 0.0)
        assertTrue(u.any { it.kind == UnitKind.WORD && it.text == "את" })
        assertTrue(u.any { it.kind == UnitKind.WORD && it.text == "פנס" })
    }

    @Test
    fun `writes glued words apart for a second reading`() {
        val respacer = Respacer(vocabulary)
        assertEquals("תעלו את העוצמה", respacer.respace("תעלואת העוצמה"))
        assertEquals("תכבה את הפנס", respacer.respace("תכבהאתהפנס"))
        assertEquals("תדליק את, הפנס!", respacer.respace("תדליק את, הפנס!") ?: "תדליק את, הפנס!")
        assertEquals(null, respacer.respace("תדליק את הפנס"), "nothing glued")
        assertEquals(null, respacer.respace("לאמא"), "an unknown word that is not two known ones")
    }

    @Test
    fun `a word of a place that is known is not written apart`() {
        val known = Vocabulary(keys("לא", "שדוד", "מא", "שקלון", "את", "פנס"), verbForms = keys("תכבה"), traps = keys())
        assertEquals("לא שדוד", Respacer(known).respace("לאשדוד"))
        val respacer = Respacer(known, PlaceNames(setOf("אשדוד", "אשקלון")))
        assertEquals(null, respacer.respace("לאשדוד"))
        assertEquals(null, respacer.respace("ליבנה מאשקלון"))
        assertEquals("תכבה את הפנס", respacer.respace("תכבהאתהפנס"))
    }

    @Test
    fun `marks fillers, phrase fillers and repeated words`() {
        val please = units("תדליק בבקשה").single { it.kind == UnitKind.FILLER }
        assertTrue(please.filler!!.ownedBy(5))
        val phrase = units("אני רוצה שתדליק").single { it.kind == UnitKind.FILLER }
        assertEquals("אני רוצה ש", phrase.text)
        assertEquals("תדליק", words("אני רוצה שתדליק").last())
        val packOnly = units("נו כבר תדליק").single { it.kind == UnitKind.FILLER }
        assertTrue(packOnly.filler!!.ownedBy(2))
        assertFalse(packOnly.filler!!.ownedBy(1))
        val twice = builder.build("תדליק, תדליק")
        val repeat = twice.unitsFrom.flatMap { it }.filter { it.kind == UnitKind.FILLER }
        assertEquals(1, repeat.size, "only the second word is a repeat")
        assertEquals(twice.boundaryNode(2), repeat[0].from)
    }

    @Test
    fun `node ids grow from left to right and spans give the original text`() {
        val lattice = builder.build("תוסיף חָלָב לרשימת קניות")
        for (units in lattice.unitsFrom) for (u in units) assertTrue(u.to > u.from, "$u")
        val start = lattice.boundaryNode(1)
        val end = lattice.boundaryNode(2)
        assertEquals("חָלָב", lattice.spanRaw(start, end))
        assertEquals("חלב", lattice.spanText(start, end))
        assertEquals(listOf("חלב", "לרשימת"), lattice.spanWords(start, lattice.boundaryNode(3)))
        assertEquals(lattice.size - 1, lattice.end)
    }

    @Test
    fun `a leading filler is one only at the start of the request, and a trailing one only at its end`() {
        val placed = LatticeBuilder(
            vocabulary,
            fillers + listOf(
                FillerPhrase(
                    listOf(HebrewNormalizer.key("טוב")),
                    lastIsProclitic = false,
                    global = true,
                    scopes = IntArray(0),
                    leading = true,
                ),
                FillerPhrase(
                    listOf(HebrewNormalizer.key("שלום")),
                    lastIsProclitic = false,
                    global = true,
                    scopes = IntArray(0),
                    leading = true,
                ),
                FillerPhrase(
                    listOf(HebrewNormalizer.key("תודה")),
                    lastIsProclitic = false,
                    global = true,
                    scopes = IntArray(0),
                    trailing = true,
                ),
            ),
        )
        fun fillerWords(text: String) =
            placed.build(text).unitsFrom.flatMap { it }.filter { it.kind == UnitKind.FILLER }.map { it.text }

        assertEquals(listOf(HebrewNormalizer.key("שלום"), "טוב"), fillerWords("שלום, טוב תדליק פנס"))
        assertEquals(listOf("בבקשה", "טוב"), fillerWords("בבקשה טוב תדליק פנס"))
        assertEquals(emptyList<String>(), fillerWords("תאריך טוב"))
        assertEquals(emptyList<String>(), fillerWords("תדליק שלום פנס"))
        assertEquals(listOf("תודה", "בבקשה"), fillerWords("תדליק פנס תודה בבקשה"))
        assertEquals(listOf("תודה"), fillerWords("תדליק פנס, תודה."))
        assertEquals(emptyList<String>(), fillerWords("תודה פנס"))
    }
}
