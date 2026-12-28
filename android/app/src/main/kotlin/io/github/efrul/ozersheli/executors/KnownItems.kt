package io.github.efrul.ozersheli.executors

/**
 * Items of a shopping list that are known by name, for what was said with no mark between the items: a speech engine
 * that writes no commas gives "גזרים קישואים בצל כוסברה". There is a break only between two known items, so "שמן זית",
 * "חלב שקדים", "גרביים חולצות" and whatever else is not here stay as they were said.
 */
internal object KnownItems {
    private const val SHORT = 5
    private val ALIKE = mapOf('ע' to 'א', 'ת' to 'ט', 'ק' to 'כ')

    /** Several forms of one item are apart by a space, and the words of one name joined with "_". */
    private val KNOWN = keys(
        """
        גזר גזרים קישוא קישואים בצל בצלים בצל_ירוק כוסברה פטרוזיליה שורש_פטרוזיליה שמיר נענע בזיליקום סלרי שורש_סלרי כרפס
        כרוב כרובית ברוקולי חסה עגבנייה עגבניה עגבניות עגבניות_שרי מלפפון מלפפונים פלפל פלפלים גמבה גמבות חציל חצילים
        דלעת דלורית בטטה בטטות תפוח_אדמה תפוחי_אדמה תפוד תפודים תפוח תפוחים תפוח_עץ תפוחי_עץ אגס אגסים בננה בננות תפוז
        תפוזים קלמנטינה קלמנטינות לימון לימונים אשכולית אשכוליות ענבים אבטיח אבטיחים מלון מלונים אפרסק אפרסקים נקטרינות
        שזיף שזיפים מנגו אבוקדו תות תותים תות_שדה תותי_שדה רימון רימונים תמר תמרים תאנה תאנים אננס קיווי שום ראש_שום ג'ינג'ר
        סלק צנון צנונית צנוניות קולרבי לפת שומר תרד רוקט פטריות שעועית שעועית_ירוקה אפונה תירס עדשים חומוס גרגירי_חומוס
        גרגרי_חומוס אגוזים שקדים זיתים במיה ארטישוק כרישה
        חלב לחם לחמנייה לחמניה לחמניות חלה חלות פיתה פיתות ביצה ביצים גבינה גבינות גבינה_צהובה גבינה_לבנה גבינה_בולגרית
        קוטג' שמנת חמאה יוגורט יוגורטים מעדן מעדנים אשל אורז פסטה פתיתים קוסקוס בורגול קמח סוכר מלח מלח_לימון פלפל_שחור
        שמן שמן_זית שמן_קנולה חומץ קטשופ מיונז חרדל טחינה ריבה דבש שוקולד קפה תה קקאו מים מיץ מיץ_גזר קולה בירה יין
        עוף בשר בשר_טחון בשר_עוף דג דגים דג_סלמון טונה סלמון שניצל שניצלים שניצל_עוף שניצל_תירס נקניק נקניקיות
        נקניקיות_עוף קורנפלקס גרנולה עוגיות ביסלי במבה ופלים קרקרים פריכיות חטיפים גלידה עוגה שמרים אבקת_אפייה
        סודה_לשתייה פפריקה כמון כורכום קינמון רסק_עגבניות נייר_טואלט נייר_סופג מגבונים חיתולים סבון סבון_כלים שמפו
        משחת_שיניים אקונומיקה שקיות_אשפה מרכך_כביסה אבקת_כביסה נייר_כסף נייר_אפייה גפרורים סוללות
        """,
    )

    /** What the second word is a taste of: "חלב שקדים" is one item, and "חלב לימון" is two. */
    private val TASTES = buildMap {
        val fruit = words("תפוחים תפוזים ענבים לימון אשכוליות תות תותים בננה אפרסק מנגו אננס תמרים רימונים")
        put("חלב", words("שקדים אגוזים שוקולד בננה תות"))
        for (it in words("לחם לחמניות פיתות קרקרים")) put(it, words("שום זיתים אגוזים דבש"))
        for (it in words("מים מיץ תה יין בירה")) put(it, fruit + words("נענע דבש ג'ינג'ר"))
        for (it in words("יוגורט יוגורטים מעדן מעדנים גלידה ריבה עוגה עוגיות חלה חומץ")) {
            put(
                it,
                fruit + words("שוקולד דבש"),
            )
        }
        put("שמן", words("שקדים אגוזים"))
    }

    private val AMOUNTS = words(
        "קילו חצי רבע ליטר גרם יחידות חבילה חבילת חבילות שקית שקיות בקבוק בקבוקי בקבוקים קופסה קופסת קופסאות " +
            "צרור ראש תבנית מגש אחד אחת שני שתי שניים שתיים שלושה שלוש ארבעה ארבע חמישה חמש שישה שש שבעה שבע שמונה " +
            "תשעה תשע עשרה עשר",
    )

    /** Of the item before them. */
    private val DESCRIBING = words(
        "אדום אדומה אדומים אדומות ירוק ירוקה ירוקים ירוקות צהוב צהובה צהובים צהובות סגול לבן לבנה לבנים שחור שחורה " +
            "חום גדול גדולה גדולים גדולות קטן קטנה קטנים קטנות טרי טרייה טריים טריות קפוא קפואה קפואים קפואות מתוק " +
            "מתוקה טחון מלא אחיד פרוס",
    )

    private val LONGEST = KNOWN.maxOf { it.size }

    /** [text], one item as it was said, or the known items that it is made of. */
    fun split(text: String): List<String> {
        val words = text.trim().split(Regex("\\s+"))
        if (words.size < 2) return listOf(text)
        // "עגבניות 2 קילו מלפפונים קילו": how much is said after what it is of.
        val amountsAfter = words.last().isAmount()
        val items = mutableListOf(mutableListOf<String>())
        // The known item that the last one of [items] ends with, as far as it is sure that it ends there.
        var before: String? = null
        var at = 0
        while (at < words.size) {
            val amounts = words.drop(at).takeWhile { it.isAmount() }.size
            val known = knownAt(words, at + amounts)
            val ended = before != null
            when {
                amounts > 0 && !amountsAfter && known > 0 && ended -> {
                    items += mutableListOf<String>()
                    items.last() += words.subList(at, at + amounts)
                    before = null
                    at += amounts
                }

                amounts > 0 -> {
                    items.last() += words.subList(at, at + amounts)
                    at += amounts
                }

                known > 0 -> {
                    val name = words.subList(at, at + known).joinToString(" ")
                    val taste = before?.let { name in TASTES[it].orEmpty() } == true
                    if (ended && !taste) items += mutableListOf<String>()
                    items.last() += words.subList(at, at + known)
                    before = name
                    at += known
                }

                else -> {
                    // "בצל סגול"; and "מרק" in "בצל מרק גזר" may be of either.
                    if (words[at] !in DESCRIBING) before = null
                    items.last() += words[at++]
                }
            }
        }
        return items.map { it.joinToString(" ") }
    }

    /** How many words the known item at [at] has; 0 when there is none. */
    private fun knownAt(words: List<String>, at: Int): Int =
        (minOf(LONGEST, words.size - at) downTo 1).firstOrNull { key(words.subList(at, at + it)) in KNOWN } ?: 0

    private fun String.isAmount() = this in AMOUNTS || firstOrNull()?.isDigit() == true

    private fun words(text: String): Set<String> = text.split(' ').toSet()

    private fun keys(text: String): Set<List<String>> =
        text.split(Regex("\\s+")).filter(String::isNotEmpty).map { key(it.split('_')) }.toSet()

    /** Letters that sound alike are one, as in "קישועים"; not in a short word, which would be another word. */
    private fun key(words: List<String>): List<String> = words.map { word ->
        val plain = word.replace('׳', '\'')
        if (plain.length < SHORT) plain else plain.map { ALIKE[it] ?: it }.joinToString("")
    }
}
