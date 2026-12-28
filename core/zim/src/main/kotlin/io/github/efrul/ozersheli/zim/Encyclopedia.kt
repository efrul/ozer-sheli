package io.github.efrul.ozersheli.zim

import java.io.Closeable
import java.time.LocalDate
import kotlin.random.Random

/** What was found for a name that was said. */
sealed interface Lookup {
    data class Found(val article: Article) : Lookup

    /** The name has a few meanings, and none of them is the first: [options] are those that the file has. */
    data class Which(val title: String, val options: List<Article.Meaning>) : Lookup

    data object Nothing : Lookup
}

/**
 * Finds articles by what people call them. A request says "הרמב״ם" where the article is `רמב"ם`, a recognizer writes
 * "תל אביב יפו" for `תל אביב-יפו`, and a hand on a keyboard misses a letter. Wikipedia itself knows many names of each
 * article (redirects), so a name is first looked for as it is, and then in the few ways it can differ.
 */
class Encyclopedia(private val zim: ZimFile) : Closeable by zim {
    /** What the file calls itself: "ויקיפדיה". */
    val title: String? by lazy { zim.metadata("Title") }

    /** The day it was packed, as the file writes it: `2026-10-31`. */
    val date: String? by lazy { zim.metadata("Date") }

    /** The article that [said] names, or the meanings it has. Throws [ZimException] when the file is damaged. */
    fun find(said: String): Lookup {
        val name = plain(said)
        if (name.isEmpty()) return Lookup.Nothing
        (names(name) + marked(name) + unkinded(name)).firstNotNullOfOrNull { one -> named(one)?.let { one to it } }
            ?.let { (called, entry) -> return listed(called, entry) }
        surname(name)?.let { return it }
        val near = nearest(name)
        if (near != null && near.away == 0) return read(near.entry)
        return meanings(name).takeIf { it != Lookup.Nothing } ?: near?.let { read(it.entry) }
            ?: chapter(name).takeIf { it != Lookup.Nothing }
            // Only when there is nothing of the whole name, which also takes in what is close to the rest of it.
            ?: KINDS.firstOrNull(name::startsWith)?.let { find(name.removePrefix(it)) } ?: Lookup.Nothing
    }

    /**
     * The article of [said] that says [fact] as of [today]. A name can be of a ship and of the film about it, so when the
     * first article does not say who played in it, those that are titled as a film are looked at. What [find] gives, when
     * none of them says it.
     */
    fun find(said: String, fact: Fact, today: LocalDate): Lookup {
        val first = find(said)
        if (fact.kinds.isEmpty() || (first is Lookup.Found && fact.of(first.article, today) != null)) return first
        val name = plain(said)
        val works = names(name).flatMap { one -> fact.kinds.asSequence().map { "$one ($it" } }
            .flatMap { zim.startingWith(it.replace(' ', '_'), MAX_LONGER) }
            .distinctBy { zim.resolve(it).index }.take(MAX_LONGER)
            .mapNotNull { entry -> (read(entry) as? Lookup.Found)?.let { entry to it } }
            .filter { (_, found) -> fact.of(found.article, today) != null }.toList()
        return when (works.size) {
            0 -> first
            1 -> works.single().second
            else -> Lookup.Which(name, works.map { it.first.asMeaning() })
        }
    }

    /** "הכלכלה של יפן": the article "כלכלת יפן", or what the article "יפן" says in its chapter "כלכלה". */
    private fun chapter(said: String): Lookup {
        val subject = said.substringBefore(OF)
        val name = said.substringAfter(OF, "")
        if (name.isBlank() || subject.count { it == ' ' } >= MOST_WORDS) return Lookup.Nothing
        val bare = subject.removePrefix("ה")
        if (bare.endsWith("ה")) named(bare.dropLast(1) + "ת " + name)?.let { return read(it) }
        val article = (names(name).firstNotNullOfOrNull(::named)?.let(::read) as? Lookup.Found)?.article
        return article?.chapter(subject)?.let(Lookup::Found) ?: Lookup.Nothing
    }

    /** What [entry] is, which is called [name]. */
    private fun listed(name: String, entry: ZimEntry): Lookup {
        val found = read(entry)
        if (found != Lookup.Nothing) return found
        // In a file with the openings only, the lists of the meanings of a name are often empty: "שמש", beside
        // "השמש", the article itself, and "שמש (סמל)".
        val others = listOf(if (name.startsWith("ה")) name.drop(1) else "ה$name") + STATES.map { it + name }
        return others.firstNotNullOfOrNull { other -> named(other)?.let(::read)?.takeIf { it is Lookup.Found } }
            ?: meanings(name, MAX_LISTED)
    }

    /** "המשורר ביאליק": who is called by the last name alone, and not what the name itself is, as "המשורר כהן" would be. */
    private fun surname(said: String): Lookup? {
        val name = ROLES.firstOrNull(said::startsWith)?.let(said::removePrefix)?.takeIf { ' ' !in it } ?: return null
        val entry = named(name) ?: return null
        return listed(name, entry).takeIf { entry.redirect != null || it is Lookup.Which }
    }

    /** What titles that begin with [name] can mean: "תות (פרי)", or "הכותל המערבי" for "הכותל". */
    private fun meanings(name: String, most: Int = MAX_LONGER): Lookup {
        val found = longer("$name (", most).ifEmpty { longer("$name ") }
        return when (found.size) {
            0 -> Lookup.Nothing
            1 -> read(found.single())
            else -> Lookup.Which(name, found.map { it.asMeaning() })
        }
    }

    /** The article at [path], as a link or a meaning gives it. */
    fun open(path: String): Lookup = zim.find(path)?.let(::read) ?: Lookup.Nothing

    /**
     * An article to read for its own sake, by [random]: one whose opening says something, and not a list, a year or a day.
     * It is read aloud to who did not choose it, so not of sex or of violence either.
     */
    fun any(random: Random): Lookup {
        repeat(MAX_TRIES) {
            val entry = zim.any(random)?.let(zim::resolve)?.takeIf { it.isArticle } ?: return@repeat
            if (LISTED.any(entry.title::startsWith) || entry.title.any(Char::isDigit)) return@repeat
            val found = read(entry) as? Lookup.Found ?: return@repeat
            val opening = found.article.paragraphs.first().text
            if (opening.length >= WORTH_READING && !UNASKED.containsMatchIn(opening)) return found
        }
        return Lookup.Nothing
    }

    private fun read(entry: ZimEntry): Lookup = follow(entry, MAX_LISTS)

    /** [lists]: how many lists of one meaning may lead on. In a damaged file they can lead to each other for ever. */
    private fun follow(entry: ZimEntry, lists: Int): Lookup {
        val target = zim.resolve(entry)
        if (!target.isArticle) return Lookup.Nothing
        val article = ArticleText.of(zim.content(target).decodeToString(), target.title.replace('_', ' '))
        if (article.meanings.isEmpty()) {
            return if (article.paragraphs.isEmpty()) Lookup.Nothing else Lookup.Found(article)
        }
        val here = article.meanings.filter { zim.find(it.path) != null }
        return when (here.size) {
            0 -> Lookup.Nothing

            1 -> zim.find(here.single().path)?.takeIf { lists > 0 }?.let { follow(it, lists - 1) }
                ?.takeIf { it is Lookup.Found } ?: Lookup.Nothing

            else -> Lookup.Which(article.title.substringBefore(" ("), here)
        }
    }

    private fun named(name: String): ZimEntry? = (zim.find(name.replace(' ', '_')) ?: zim.findTitle(name))
        ?.takeIf { it.redirect != null || it.isArticle }

    /** The articles whose titles start with [beginning]. Empty when there are many: a first name says little. */
    private fun longer(beginning: String, most: Int = MAX_LONGER): List<ZimEntry> {
        if (beginning.length < SHORTEST_BEGINNING) return emptyList()
        val found = zim.startingWith(beginning.replace(' ', '_'), MAX_LONGER_NAMES)
        if (found.size == MAX_LONGER_NAMES) return emptyList()
        // Each article once, by the name of it that is first here and not by its title: "תות (פרי)", and not "תחות".
        return found.map { it to zim.resolve(it) }.distinctBy { it.second.index }
            .filter { (_, article) -> article.isArticle && !article.path.endsWith(MEANINGS_OF) }
            .map { it.first }.takeIf { it.size <= most }.orEmpty()
    }

    private val ZimEntry.isArticle: Boolean get() = mime?.startsWith("text/html") == true

    private fun ZimEntry.asMeaning(): Article.Meaning = Article.Meaning(path, title.replace('_', ' '), "")

    private class Near(val entry: ZimEntry, val away: Int)

    /** The title closest to [name]: one letter away, or two in a long name, and with the same beginning. */
    private fun nearest(name: String): Near? {
        if (name.length < SHORTEST_GUESS) return null
        val allowed = if (name.length >= LONG_NAME) 2 else 1
        val wanted = bare(name)
        val near = zim.startingWith(name.take(SAME_BEGINNING).replace(' ', '_'), MAX_NEAR)
            .map { it to distance(bare(it.title.replace('_', ' ')), wanted, allowed) }
            .filter { it.second <= allowed }
        val best = near.minOfOrNull { it.second } ?: return null
        // Names that are as close as each other, and are not one article: nothing says which was meant.
        return near.filter { it.second == best }.map { zim.resolve(it.first) }.distinctBy { it.index }.singleOrNull()
            ?.let { Near(it, best) }
    }

    companion object {
        private const val OF = " של "

        /** Most of the entries of a file are redirects and pictures. */
        private const val MAX_TRIES = 500
        private const val WORTH_READING = 120
        private val UNASKED =
            Regex("סקס|פורנו|ארוטי|אורגזמ|אברי? המין|יחסי מין|זנות|אונס|אינוס|רצח|טבח|התאבד|עינוי")
        private val LISTED = listOf("רשימת ", "רשימה ", "קטגוריה:", "פורטל:", "עזרה:", "תבנית:")
        private const val MOST_WORDS = 3
        private const val SHORTEST_GUESS = 5
        private const val LONG_NAME = 9
        private const val SAME_BEGINNING = 3
        private const val SHORTEST_BEGINNING = 3
        private const val MAX_LONGER = 8

        /** Of a name that the wiki has a list of meanings for: they are its meanings, and not other names. */
        private const val MAX_LISTED = 20
        private const val MEANINGS_OF = "(פירושונים)"
        private const val MAX_LISTS = 3
        private const val MAX_LONGER_NAMES = 40
        private const val MAX_NEAR = 3_000
        private const val MAX_WORDS_TO_JOIN = 5

        private val NIQQUD = Regex("[\u0591-\u05BD\u05BF\u05C1\u05C2\u05C4\u05C5\u05C7]")
        private val QUOTES = Regex("[\u05F4\u201C\u201D\u201E]")
        private val APOSTROPHES = Regex("[\u05F3\u2018\u2019`\u00B4]")
        private val SPACES = Regex("""[\s_]+""")
        private val LETTERS_ALONE = Regex("[א-ת]{2,6}")
        private const val KING = "המלך "
        private val TITLES = listOf(
            "הרב ", "רבי ", "רב ", "ר' ", "הרבי ", "פרופסור ", "פרופ' ", "דוקטור ", "ד\"ר ", "האדמו\"ר ", "מר ",
            "גברת ",
        )
        private val ROLES = listOf(
            "הנשיא ", "השר ", "ראש הממשלה ", KING, "הסופר ", "הסופרת ", "המשורר ", "המשוררת ", "הזמר ", "הזמרת ",
            "המלחין ", "הצייר ", "המדען ", "הרמטכ\"ל ",
        )

        /** What is said of a thing before its name: "המספר פאי". */
        private val KINDS = listOf(
            "העיר ", "המדינה ", "המושג ", "המונח ", "המספר ", "המחלה ", "החג ", "הנהר ", "החיה ", "שכונת ", "השכונה ",
            "היישוב ", "המושב ", "מושב ", "הקיבוץ ", "קיבוץ ", "המושבה ", "הכפר ", "האי ", "ההר ",
        )

        /** The letters that a geresh gives another sound, which a recognizer leaves out: "זבוטינסקי". */
        private const val WITH_GERESH = "גזצ"
        private const val MAX_GERESH = 4
        private val SHORT_WORD = Regex("[א-ת]{2,4}")

        /** What a state is called in full, when its name alone has more meanings: "סין". */
        private val STATES = listOf("הרפובליקה העממית של ", "רפובליקת ", "ממלכת ", "מדינת ")

        /** What is said after the name of who died. */
        private val BLESSINGS = listOf(" ז\"ל", " זצ\"ל", " זצוק\"ל", " זי\"ע", " זיע\"א", " הי\"ד", " ע\"ה")

        /** [said] with the quotes that titles have, without vowels and without the marks around it. */
        internal fun plain(said: String): String = said
            .replace(NIQQUD, "")
            .replace(QUOTES, "\"")
            .replace(APOSTROPHES, "'")
            .replace('־', '-')
            .replace(SPACES, " ")
            .trim(' ', '?', '!', '.', ',', ':')
            .let { if (it.count { c -> c == '"' } == 2) it.removeSurrounding("\"") else it }
            // The mark at the end of a request is not of its last name: "תות (פרי".
            .let { if ('(' in it && ')' !in it) "$it)" else it }
            .let { name -> BLESSINGS.firstOrNull(name::endsWith)?.let(name::removeSuffix) ?: name }

        /** [name], and what it could be called in its place, the likeliest first. */
        internal fun names(name: String): Sequence<String> = sequence {
            // "הרב עובדיה יוסף" is "עובדיה יוסף", but "הרב כהן" is not "כהן".
            val untitled = (TITLES + ROLES).filter(name::startsWith).map { name.removePrefix(it) }.filter { ' ' in it }
            val said = (sequenceOf(name) + untitled).flatMap { sequenceOf(it, it.replace('-', ' ')) }.distinct()
            for (one in said) {
                yield(one)
                // Wikipedia writes the first letter of every title as a capital.
                if (one[0] in 'a'..'z') yield(one.replaceFirstChar(Char::uppercaseChar))
                val bare = if (one.startsWith("ה") && one.length > 3) one.drop(1) else null
                if (bare != null) yield(bare)
                // The letters of an abbreviation, which a recognizer writes as a word: "רמבם", "הרמבם".
                for (word in listOfNotNull(bare, one)) if (LETTERS_ALONE.matches(word)) yield(abbreviated(word))
                yield("ה$one")
                val words = one.split(' ')
                if (words.size in 2..MAX_WORDS_TO_JOIN) {
                    // "תל אביב יפו", "בן גוריון".
                    for (i in 1 until words.size) {
                        yield(words.take(i).joinToString(" ") + "-" + words.drop(i).joinToString(" "))
                    }
                    yield(words.joinToString("-"))
                    // "מלחמת עולם השנייה": the article of the second word is said, or left out, as it comes.
                    val last = words.last()
                    val other = if (last.startsWith("ה") && last.length > 3) last.drop(1) else "ה$last"
                    yield((words.dropLast(1) + other).joinToString(" "))
                }
            }
        }

        /** [name] with the marks that are not heard: "ז'בוטינסקי", and "ש\"י עגנון" of "שי עגנון". */
        internal fun marked(name: String): Sequence<String> = sequence {
            val at = name.indices.filter { name[it] in WITH_GERESH && name.getOrNull(it + 1) != '\'' }
            if (at.size <= MAX_GERESH) {
                // Fewer marks first: every letter may have one or not.
                for (chosen in (1 until (1 shl at.size)).sortedBy(Int::countOneBits)) {
                    val marks = at.filterIndexed { i, _ -> chosen and (1 shl i) != 0 }.toSet()
                    yield(name.indices.joinToString("") { if (it in marks) "${name[it]}'" else "${name[it]}" })
                }
            }
            // Of a name without its title or role, too.
            val alone = (TITLES + ROLES).firstOrNull(name::startsWith)?.let(name::removePrefix) ?: name
            val first = alone.substringBefore(' ')
            if (first != alone && SHORT_WORD.matches(first)) yield(abbreviated(first) + alone.removePrefix(first))
            // "המלך שלמה" is under "שלמה המלך".
            if (name.startsWith(KING)) yield(name.removePrefix(KING) + " " + KING.trim())
        }

        private fun unkinded(name: String): Sequence<String> =
            KINDS.asSequence().filter(name::startsWith).flatMap { names(name.removePrefix(it)) }

        private fun abbreviated(word: String): String = word.dropLast(1) + "\"" + word.last()

        /** Letters only, and those that sound alike as one: how close two names are does not depend on marks. */
        private fun bare(name: String): String = name.filter { it.isLetterOrDigit() || it == ' ' }.lowercase()

        /** How many letters are different between [a] and [b]; more than [limit] is any number above it. */
        internal fun distance(a: String, b: String, limit: Int): Int {
            if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
            var before = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val row = IntArray(b.length + 1)
                row[0] = i
                for (j in 1..b.length) {
                    val change = before[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                    row[j] = minOf(change, before[j] + 1, row[j - 1] + 1)
                }
                if (row.min() > limit) return limit + 1
                before = row
            }
            return before[b.length]
        }
    }
}
