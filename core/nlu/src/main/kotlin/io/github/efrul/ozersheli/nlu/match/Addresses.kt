package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.slots.HouseNumbers
import io.github.efrul.ozersheli.nlu.slots.SlotWords

/**
 * The names of [io.github.efrul.ozersheli.nlu.Known.ADDRESSES]: what is a place to go to with no other word beside it.
 * The device gives none of them, for they are the same on every phone: a place of the lexicon ("חיפה", "הכותל"), a street
 * and a house ("הרצל 14", "רחוב הדקל 5 בחולון", "ביאליק ארבע עשרה") and a site by its kind ("קניון עזריאלי").
 * docs/nlu/stage1-rules.md §2.4.
 */
internal class Addresses(private val places: PlaceNames, private val fuzzy: HebrewFuzzy) :
    InstalledApps(emptyList()) {
    override val maxWords: Int get() = MAX_WORDS

    override val isEmpty: Boolean get() = false

    override fun distance(words: List<String>): Double? = if (isAddress(words)) 0.0 else null

    private fun isAddress(said: List<String>): Boolean {
        if (said.isEmpty() || said.size > MAX_WORDS) return false
        val keys = said.map(SlotWords::key)
        if (places.isPlace(keys)) return keys.none { it in PEOPLE }
        val words = HouseNumbers.inDigits(said.joinToString(" ")).split(' ')
        val house = words.indexOfLast { it.matches(HOUSE) }
        if (house > 0) return isStreet(words.take(house).map(SlotWords::key), words.drop(house + 1).map(SlotWords::key))
        return keys.size in 2..SITE_WORDS && keys[0] in SITES &&
            keys.drop(1).all { it.matches(HEBREW) && !hasLetterBefore(it) }
    }

    /** Whether [street] and a house are an address, with the town [after] it. */
    private fun isStreet(street: List<String>, after: List<String>): Boolean {
        val kind = street[0] in STREETS
        val name = if (kind) street.drop(1) else street
        if (name.isEmpty() || name.size > STREET_WORDS || name.any { word -> word.any { it.isDigit() } }) return false
        val inTown =
            after.isNotEmpty() &&
                (places.isPlace(after) || places.isPlace(listOf(after[0].removePrefix(IN)) + after.drop(1)))
        if (after.isNotEmpty() && !inTown) return false
        if (kind) return true
        // "קו 14" and "פרק 14" are no streets.
        return name.none { fuzzy.isNoun(it) || it in NOT_STREETS || !it.matches(HEBREW) || hasLetterBefore(it) }
    }

    /** Whether [key] is a word after a letter, and no name: "לרחוב", "באוטובוס", "לחיפה". */
    private fun hasLetterBefore(key: String): Boolean = SlotWords.strippedReadings(key, BEFORE_NAME)
        .any { it in STREETS || fuzzy.isNoun(it) || places.isPlace(listOf(it)) }

    private companion object {
        const val MAX_WORDS = 9
        const val STREET_WORDS = 4
        const val SITE_WORDS = 4
        const val IN = "ב"
        const val BEFORE_NAME = "ובלמ"
        val HOUSE = Regex("""[1-9]\d{0,2}(/\d{1,2})?""")

        /** The lexicon has whose home is a place to go to, but "לאמא" may be a call or a message as well. */
        val PEOPLE = SlotWords.keys("סבתא", "סבא", "אמא", "אימא", "אבא", "הורים", "ההורים")
        val HEBREW = Regex("""[א-ת"'׳״-]+""")
        val STREETS = SlotWords.keys("רחוב", "רח", "שדרות", "שד", "סמטת")
        val SITES = SlotWords.keys(
            "קניון", "כיכר", "ככר", "פארק", "מלון", "צומת", "מחלף", "אצטדיון", "מוזיאון", "נמל", "קיבוץ",
            "מושב", "רחוב", "שדרות",
        )
        val NOT_STREETS = SlotWords.keys(
            "קו", "פרק", "עמוד", "דף", "תחנה", "ערוץ", "מזמור", "סעיף", "טיימר", "שעה", "סימן", "ניווט",
            "מסלול", "דרך", "וייז", "ווייז", "וויז",
        )
    }
}
