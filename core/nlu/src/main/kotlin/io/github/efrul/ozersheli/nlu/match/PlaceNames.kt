package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.slots.SlotWords
import io.github.efrul.ozersheli.nlu.slots.WhenWords

/**
 * The places that the lexicon names ([io.github.efrul.ozersheli.nlu.Lexicon.places]). They tell where the name of a
 * place ends, and where a trip starts: "ליבנה | מאשקלון" (docs/nlu/stage1-rules.md §3). The letter מ alone does not
 * tell: "מלאכי" of "לקריית מלאכי" starts with it too.
 *
 * Words are comparison keys ([io.github.efrul.ozersheli.nlu.text.HebrewNormalizer.key]).
 */
internal class PlaceNames(names: Set<String>) {
    private val names: Set<List<String>> = names.flatMapTo(HashSet()) { name ->
        val keys = SlotWords.words(name).map(SlotWords::key)
        // "התחנה המרכזית" is "לתחנה המרכזית" after a letter.
        val both = keys.size > 1 && keys[0].startsWith(THE) && keys[1].startsWith(THE)
        if (both) listOf(keys, listOf(keys[0].substring(1)) + keys.drop(1)) else listOf(keys)
    }
    private val maxWords = this.names.maxOfOrNull { it.size } ?: 0
    private val words: Set<String> = this.names.flatMapTo(HashSet()) { it }

    /**
     * Whether the word at [i] of [keys] says where a trip starts: a מ before a place that is known ("מאשקלון", "מפתח
     * תקווה"), before "here" ("מכאן"), before ה ("מהתחנה", "מהבית") or before a word that a name goes on after ("מרחוב
     * הרצל", "מקניון הזהב").
     *
     * It is not a word that is itself of a name ("לקריית מלאכי", "לירושלים מלחה"), nor one that says when or how
     * ("מהבוקר", "מהר").
     */
    fun startsOrigin(keys: List<String>, i: Int): Boolean {
        val key = keys[i]
        if (!key.startsWith(FROM) || goesOn(keys, i)) return false
        if (i > 0 && SlotWords.matches(keys[i - 1], BEFORE_REST_OF_NAME)) return false
        if (key == FROM) return i + 1 < keys.size && !WhenWords.isNumber(keys[i + 1])
        val from = placeAfterFrom(keys, i)
        val own = nameAt(keys, i)
        if (from > 0 || own > 0) return from > own
        val rest = key.substring(1)
        if (key in NOT_FROM || WhenWords.isNumber(rest) || WhenWords.isDay(rest)) return false
        if (rest in HERE || (rest.length >= MIN_NAME && rest.startsWith(THE))) return true
        return (rest in BEFORE_REST_OF_NAME || rest in KINDS) && i + 1 < keys.size
    }

    /** Whether the word [key] is the whole name of a place: "לוד", and not "אביב". */
    fun isName(key: String): Boolean = listOf(key) in names

    /** How many words of [keys] from [i] are a מ and a place that is known: 2 for "מתל אביב"; 0 when they are not. */
    fun placeAfterFrom(keys: List<String>, i: Int): Int = placeAfter(FROM, keys, i)

    /**
     * Whether the word at [i] of [keys] says where a trip goes, right after where it starts: a ל before a place that is
     * known, after another one: "ליפו" of "מתל אביב ליפו", and not "לירושלים" of "מהכניסה לירושלים".
     */
    fun startsDestination(keys: List<String>, i: Int): Boolean =
        placeAfter(TO, keys, i) > 0 && !goesOn(keys, i) && (maxOf(0, i - maxWords) until i).any { from ->
            (SlotWords.strippedReadings(keys[from], BEFORE_NAME) + keys[from])
                .any { first -> listOf(first) + keys.subList(from + 1, i) in names }
        }

    /**
     * Whether the word at [i] of [keys] is a ל and a place that is known: "לחיפה" is where to go, and the name of no
     * place. "לוד" is one.
     */
    fun isToPlace(keys: List<String>, i: Int): Boolean = placeAfter(TO, keys, i) > nameAt(keys, i) && !goesOn(keys, i)

    /** Whether the word at [i] of [keys] goes on with the name before it: "שבע" of "באר שבע", "לציון" of "ראשון לציון". */
    fun goesOn(keys: List<String>, i: Int): Boolean =
        (maxOf(0, i - maxWords + 1) until i).any { from -> from + longestAt(keys, from) > i }

    /** Whether the word at [i] of [keys] is in a name of several words: "שבע" of "באר שבע", "מאה" of "למאה שערים". */
    fun isInName(keys: List<String>, i: Int): Boolean = longestAt(keys, i) > 1 || goesOn(keys, i)

    /**
     * Whether [keys] start with a name, or with a word that a name goes on after: "תל אביב חיפה", "תחנת הרכבת". With no
     * מ before them, only these are where a trip starts: "כרטיס" of "כרטיס רכבת לחיפה" is not.
     */
    fun mayStart(keys: List<String>): Boolean =
        nameAt(keys, 0) > 0 || (keys.size > 1 && (keys[0] in BEFORE_REST_OF_NAME || keys[0] in KINDS))

    /** Whether [key] is where the one who asks is, also after a letter: "לכאן", "מפה", and not "המפה". */
    fun isHere(key: String): Boolean = SlotWords.matches(key, HERE, BEFORE_NAME)

    /** Whether [key] is a word of a name: "ציונה" of "נס ציונה". */
    fun hasWord(key: String): Boolean = key in words

    /** Whether [keys] are the whole name of a place, of several words: "אושר עד", "תחנת הדלק". */
    fun isLongName(keys: List<String>): Boolean = keys.size > 1 && keys in names

    /** Whether [keys] are the whole name of a place, also with ה or without it: "חיפה", "באר שבע", "כותל המערבי". */
    fun isPlace(keys: List<String>): Boolean = keys.isNotEmpty() && (
        keys in names || (listOf(keys[0].removePrefix("ה")) + keys.drop(1)) in names ||
            (listOf("ה" + keys[0]) + keys.drop(1)) in names
        )

    /** Whether [keys] end with a name, also after a letter: "הקניון בתל אביב". */
    fun endWithName(keys: List<String>): Boolean = keys.indices.any { it + longestAt(keys, it) == keys.size }

    private fun placeAfter(letter: String, keys: List<String>, i: Int): Int =
        if (keys[i].startsWith(letter)) nameAt(listOf(keys[i].substring(1)) + keys.subList(i + 1, keys.size), 0) else 0

    /** How many words the longest name has that starts at [from] of [keys], also after a letter: 2 for "לבאר שבע". */
    private fun longestAt(keys: List<String>, from: Int): Int =
        (SlotWords.strippedReadings(keys[from], BEFORE_NAME) + keys[from])
            .maxOf { first -> nameAt(listOf(first) + keys.subList(from + 1, keys.size), 0) }

    /** How many words the longest name has that is the words of [keys] from [from]; 0 when none is. */
    private fun nameAt(keys: List<String>, from: Int): Int =
        (minOf(maxWords, keys.size - from) downTo 1).firstOrNull { keys.subList(from, from + it) in names } ?: 0

    companion object {
        val NONE = PlaceNames(emptySet())

        const val FROM = "מ"
        private const val TO = "ל"
        private const val THE = 'ה'
        private const val MIN_NAME = 3

        /** The letters before the name of a place: "לחיפה", "ומחיפה". */
        private const val BEFORE_NAME = "ובלמ"

        /** Where the one who asks is. It is said like a place, and names none. */
        private val HERE: Set<String> = SlotWords.keys("כאן", "פה")

        /** Before a name, after ל or ב: "לכיוון ירושלים" goes to "ירושלים". */
        val DIRECTION: String = SlotWords.key("כיוון")

        /** Words that are no name of a place without the one after them ("תחנת הרכבת", "רמת גן"). */
        val BEFORE_REST_OF_NAME: Set<String> = SlotWords.keys(
            "כיוון", "תחנת", "שכונת", "קריית", "קרית", "רמת", "גבעת", "פסגת", "נחלת", "אוניברסיטת", "מכללת", "ישיבת",
            "עיריית", "מסעדת", "רחוב",
        )

        /** Words that say what a place is, before its name: "מקניון הזהב", "מכיכר רבין", "מבית הספר". */
        private val KINDS: Set<String> = SlotWords.keys(
            "קניון", "בית", "כפר", "קיבוץ", "מושב", "נווה", "נוה", "נמל", "שדה", "כיכר", "פארק", "מרכז", "צומת", "מחלף",
            "מסוף", "מלון", "סניף", "אולם", "אולמי", "מתחם", "טרמינל", "שער", "שדרות", "חוף", "אזור", "מחנה", "בסיס",
            "תל", "גן", "שוק", "משרד", "לשכת", "מוזיאון", "מגדל", "היכל", "בניין", "קמפוס", "חניון", "קבר", "מערת",
            "נחל", "יער", "אצטדיון", "בריכת", "מכון", "מחסום", "מעבר", "גשר", "מגרש", "מדרשת", "סמטת",
        )

        /** Words that start with מה and do not say from where: when, how, a question, and names of streets. */
        private val NOT_FROM: Set<String> = SlotWords.keys(
            "מהר", "מהיר", "מהירה", "מהירים", "מהירות", "מהיום", "מהבוקר", "מהצהריים", "מהערב", "מהלילה", "מהשעה",
            "מהשבוע", "מהחודש", "מהשנה", "מהרגע", "מהפעם", "מההתחלה", "מהסוף", "מהם", "מהן", "מהו", "מהי", "מהדרין",
            "מהנדס", "מהנדסים", "מהר״ל", "מהרי״ל", "מהר״ם", "מהרש״א", "מהרש״ל", "מהרש״ם", "מהרי״ץ",
        )
    }
}
