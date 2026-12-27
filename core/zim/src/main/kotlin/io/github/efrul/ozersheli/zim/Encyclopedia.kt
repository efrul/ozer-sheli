package io.github.efrul.ozersheli.zim

import java.io.Closeable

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
        names(name).firstNotNullOfOrNull(::named)?.let { entry ->
            val found = read(entry)
            if (found != Lookup.Nothing) return found
            // In a file with the openings only, the lists of the meanings of a name are often empty: "שמש", beside
            // "השמש", the article itself, and "שמש (סמל)".
            val others = listOf(if (name.startsWith("ה")) name.drop(1) else "ה$name") + STATES.map { it + name }
            return others.firstNotNullOfOrNull { other -> named(other)?.let(::read)?.takeIf { it is Lookup.Found } }
                ?: meanings(name, MAX_LISTED)
        }
        val near = nearest(name)
        if (near != null && near.away == 0) return read(near.entry)
        return meanings(name).takeIf { it != Lookup.Nothing } ?: near?.let { read(it.entry) } ?: Lookup.Nothing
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

    private fun read(entry: ZimEntry): Lookup {
        val target = zim.resolve(entry)
        if (!target.isArticle) return Lookup.Nothing
        val article = ArticleText.of(zim.content(target).decodeToString(), target.title.replace('_', ' '))
        if (article.meanings.isEmpty()) {
            return if (article.paragraphs.isEmpty()) Lookup.Nothing else Lookup.Found(article)
        }
        val here = article.meanings.filter { zim.find(it.path) != null }
        return when (here.size) {
            0 -> Lookup.Nothing
            1 -> open(here.single().path).takeIf { it is Lookup.Found } ?: Lookup.Nothing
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
        private const val SHORTEST_GUESS = 5
        private const val LONG_NAME = 9
        private const val SAME_BEGINNING = 3
        private const val SHORTEST_BEGINNING = 3
        private const val MAX_LONGER = 8

        /** Of a name that the wiki has a list of meanings for: they are its meanings, and not other names. */
        private const val MAX_LISTED = 20
        private const val MEANINGS_OF = "(פירושונים)"
        private const val MAX_LONGER_NAMES = 40
        private const val MAX_NEAR = 3_000
        private const val MAX_WORDS_TO_JOIN = 5

        private val NIQQUD = Regex("[\u0591-\u05BD\u05BF\u05C1\u05C2\u05C4\u05C5\u05C7]")
        private val QUOTES = Regex("[\u05F4\u201C\u201D\u201E]")
        private val APOSTROPHES = Regex("[\u05F3\u2018\u2019`\u00B4]")
        private val SPACES = Regex("""[\s_]+""")
        private val LETTERS_ALONE = Regex("[א-ת]{2,6}")
        private val TITLES = listOf(
            "הרב ", "רבי ", "רב ", "ר' ", "הרבי ", "פרופסור ", "פרופ' ", "דוקטור ", "ד\"ר ", "האדמו\"ר ", "מר ",
            "גברת ",
        )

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
            .let { name -> BLESSINGS.firstOrNull(name::endsWith)?.let(name::removeSuffix) ?: name }

        /** [name], and what it could be called in its place, the likeliest first. */
        internal fun names(name: String): Sequence<String> = sequence {
            // "הרב עובדיה יוסף" is "עובדיה יוסף", but "הרב כהן" is not "כהן".
            val untitled = TITLES.filter(name::startsWith).map { name.removePrefix(it) }.filter { ' ' in it }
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
