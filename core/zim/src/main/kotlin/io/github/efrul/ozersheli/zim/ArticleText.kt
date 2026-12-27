package io.github.efrul.ozersheli.zim

/** What an article says, without its HTML: what a person would read aloud from it. */
data class Article(
    /** As the article is titled: `רמב"ם`. */
    val title: String,
    val paragraphs: List<Paragraph>,
    /** The rows of the box at its side, by their names: `לידה` to `2 במאי 1860, פשט`. */
    val facts: Map<String, String> = emptyMap(),
    /** Set for a page that lists the meanings of a name, in place of an article. */
    val meanings: List<Meaning> = emptyList(),
) {
    /**
     * A paragraph, and the [heading] of the part it is in; null before the first one. [chapter] is the main heading over
     * it: "היסטוריה" of a paragraph in "התקופה העות'מאנית".
     */
    data class Paragraph(val text: String, val heading: String? = null, val chapter: String? = heading)

    /**
     * What the article says of [subject] in a chapter of its own, "כלכלה" of "יפן", as an article: its title has both
     * names. Null when no heading has every word of [subject].
     */
    fun chapter(subject: String): Article? {
        val wanted = words(subject)
        if (wanted.isEmpty()) return null
        fun first(of: (Paragraph) -> String?) = paragraphs.mapNotNull(of).distinct()
            .filter { words(it).containsAll(wanted) }
            .minByOrNull { words(it).size }
        val main = first { it.chapter }
        val said = main ?: first { it.heading } ?: return null
        val part = paragraphs.filter { (if (main != null) it.chapter else it.heading) == said }
        return Article(
            title = "$title, $said",
            // Its own heading was said with the title.
            paragraphs = part.map { if (it.heading == said) it.copy(heading = null) else it },
            facts = emptyMap(),
            meanings = emptyList(),
        )
    }

    /** The words of a heading, without the letters that are written with them: "ההיסטוריה" and "והיסטוריה" are one. */
    private fun words(text: String): Set<String> = text.split(' ', '-', ',').map { it.trim('"', '\'', '(', ')') }
        .filter { it.isNotEmpty() }
        .map { word -> word.trimStart('ו', 'ה').ifEmpty { word } }
        .toSet()

    /** One of the meanings of a name: the [path] of its article, its [title], and what the list says of it. */
    data class Meaning(val path: String, val title: String, val text: String)
}

/**
 * Takes the text out of the HTML of a page of Wikipedia, or of another wiki that was packed by Kiwix (`mwoffliner`).
 * Tables, pictures, notes and the messages of editors are left out.
 */
object ArticleText {
    /** The article in [html], titled [title] unless the page says otherwise. */
    fun of(html: String, title: String): Article = Reader(html, title).read()

    private class Reader(private val html: String, private val title: String) {
        private val paragraphs = mutableListOf<Article.Paragraph>()
        private val facts = LinkedHashMap<String, String>()
        private val items = mutableListOf<Article.Meaning>()
        private var heading: String? = null
        private var chapter: String? = null
        private var over = false

        /** How many items of a list were added to the last paragraph, which announced it: "החברים בה הם:". */
        private var listed = 0

        fun read(): Article {
            val start = listOf("mw-parser-output", "id=\"mw-content-text\"", "<body").firstNotNullOfOrNull { mark ->
                html.indexOf(mark).takeIf { it >= 0 }
            }
            // From after the tag of the mark: the walk starts between tags.
            val walker = HtmlWalker(html, if (start == null) 0 else html.indexOf('>', start) + 1)
            walker.walk(onText = {}, onTag = { tag ->
                if (!tag.closing) block(walker, tag)
                !over && paragraphs.size < MAX_PARAGRAPHS
            })
            closeList()
            val disambiguation = isDisambiguation()
            return Article(
                title = title,
                paragraphs = settled(),
                facts = facts,
                meanings = if (disambiguation) items.distinctBy { it.path } else emptyList(),
            )
        }

        /** Without what a page says of today, up to its button: "היום בלוח העברי יום שני [ריענון]", of the day of the file. */
        private fun settled(): List<Article.Paragraph> {
            val at = paragraphs.take(FIRST_FEW).indexOfFirst { REFRESH in it.text }
            if (at < 0) return paragraphs
            val rest = paragraphs[at].let { it.copy(text = it.text.substringAfter(REFRESH).trim()) }
            return (listOf(rest) + paragraphs.drop(at + 1)).filter { it.text.length >= SHORTEST }
        }

        /** [item] of a list that the paragraph before it announced is said with it, and any other list is not. */
        private fun addToList(item: String) {
            val last = paragraphs.lastOrNull()?.takeIf { it.heading == heading } ?: return
            val said = item.trimEnd('.', ';', ',', ' ')
            if (said.isEmpty() || (listed == 0 && !last.text.endsWith(':')) || last.text.endsWith(AND_MORE)) return
            val longer = last.text + (if (listed == 0) " " else ", ") + said
            listed++
            val full = listed > 1 && longer.length > LONGEST_LIST
            paragraphs[paragraphs.lastIndex] = last.copy(text = if (full) last.text + AND_MORE else longer)
        }

        /** What was announced and is not a list that can be read, such as a table, leaves no "הם:" at the end. */
        private fun closeList() {
            val last = paragraphs.lastOrNull() ?: return
            if (listed > 0 || last.text.endsWith(':')) {
                paragraphs[paragraphs.lastIndex] = last.copy(text = last.text.trimEnd(':', ' ') + ".")
            }
            listed = 0
        }

        private fun block(walker: HtmlWalker, tag: HtmlWalker.Tag) {
            if (tag.name in ENDS_LIST) closeList()
            when {
                tag.name == "table" && INFOBOX in tag.classes -> if (facts.isEmpty()) box(walker) else walker.skip(tag)

                tag.name in SKIPPED || isLeftOut(tag) -> walker.skip(tag)

                tag.name == "p" -> inline(walker, tag).text.takeIf { it.length >= SHORTEST }?.let {
                    paragraphs += Article.Paragraph(it, heading, chapter ?: heading)
                }

                tag.name == "h2" || tag.name == "h3" -> {
                    val said = inline(walker, tag).text
                    // What comes after the article: its sources, and where else to read.
                    if (tag.name == "h2" && said in LAST_HEADINGS) over = true
                    heading = said.ifEmpty { null }
                    if (tag.name == "h2") chapter = heading
                }

                tag.name == "li" -> {
                    val item = inline(walker, tag)
                    addToList(item.text)
                    val path = item.link
                    if (path != null && item.text.isNotEmpty() && items.size < MAX_MEANINGS) {
                        // "תות – צמח ממשפחת התותיים": the title, and then what it is.
                        val about = item.text.removePrefix(item.linkText).trimStart(' ', '–', '-', ',', ':', '—')
                        items += Article.Meaning(path, item.linkText.ifEmpty { item.text }, about)
                    }
                }
            }
        }

        private class Inline(val text: String, val link: String?, val linkText: String)

        /** The text of [tag] until it closes, or until a tag that cannot be inside it. */
        private fun inline(walker: HtmlWalker, tag: HtmlWalker.Tag): Inline {
            val text = StringBuilder()
            var link: String? = null
            var linkFrom = -1
            var linkText = ""
            walker.walk(onText = { text.append(it) }, onTag = { inner ->
                when {
                    inner.closing && inner.name == tag.name -> return@walk false

                    // A list inside an item, or a paragraph that was not closed.
                    inner.name == "ul" || inner.name == "section" || (inner.closing && inner.name == "ul") ->
                        return@walk false

                    inner.closing -> if (inner.name == "a" && linkFrom >= 0) {
                        linkText = clean(text.substring(linkFrom))
                        linkFrom = -1
                    }

                    inner.name == "br" -> text.append(if (tag.name == "td" || tag.name == "th") ", " else " ")

                    inner.name in SKIPPED || isLeftOut(inner) -> walker.skip(inner)

                    inner.name == "a" && link == null -> path(inner)?.let {
                        link = it
                        linkFrom = text.length
                    }

                    inner.name == "li" || inner.name == "div" -> if (text.isNotEmpty()) text.append(", ")
                }
                true
            })
            return Inline(clean(text.toString()), link, linkText)
        }

        /** The rows of the box: a name in `th`, and what it is in the `td` after it. */
        private fun box(walker: HtmlWalker) {
            var name: String? = null
            var depth = 1
            walker.walk(onText = {}, onTag = { tag ->
                when {
                    tag.name == "table" -> depth += if (tag.closing) -1 else 1

                    tag.closing -> Unit

                    tag.name == "tr" -> name = null

                    tag.name == "th" -> name = inline(walker, tag).text.trimEnd(':').ifEmpty { null }

                    tag.name == "td" -> {
                        val said = cell(walker, tag)
                        name?.let { if (said.isNotEmpty() && facts.size < MAX_FACTS) facts.putIfAbsent(it, said) }
                        name = null
                    }

                    tag.name in SKIPPED -> walker.skip(tag)
                }
                depth > 0
            })
        }

        /** A cell can hold a list, which [inline] stops at. */
        private fun cell(walker: HtmlWalker, tag: HtmlWalker.Tag): String {
            val text = StringBuilder()
            var open = true
            walker.walk(onText = { text.append(it) }, onTag = { inner ->
                when {
                    // The second is for a cell that was not closed.
                    inner.name == "td" || inner.name == "tr" -> open = false

                    inner.closing -> Unit

                    inner.name == "br" || inner.name == "li" || inner.name == "div" -> text.append(", ")

                    inner.name in SKIPPED || isLeftOut(inner) -> walker.skip(inner)
                }
                open
            })
            return clean(text.toString())
        }

        /** What a page has and a reader does not see, or that is not of the article: notes of editors, a flag's name. */
        private fun isLeftOut(tag: HtmlWalker.Tag): Boolean = tag.classes.any { it in SKIPPED_CLASSES } ||
            tag.attribute("style")?.let(HIDDEN::containsMatchIn) == true

        /** The path of the article a link leads to: `./רמב"ם`, `../A/רמב"ם`; null for a link out of the wiki. */
        private fun path(link: HtmlWalker.Tag): String? {
            val address = link.attribute("href") ?: return null
            if (address.startsWith("#") || ':' in address.substringBefore('/') || address.startsWith("//")) return null
            val path = address.substringBefore('#').substringBefore('?').removePrefix("./")
                .replace(Regex("""^(\.\./)+([A-Z]/)?"""), "")
            return percentDecoded(path).ifEmpty { null }
        }

        /** The lists of meanings are marked by the wiki: by a box of their own, by a category or by their title. */
        private fun isDisambiguation(): Boolean = title.endsWith("(פירושונים)") || title.endsWith("(disambiguation)") ||
            DISAMBIGUATION.containsMatchIn(html)
    }

    /** [text] on one line, without what is left of what was taken out, and without what cannot be read. */
    internal fun clean(text: String): String {
        var said = text.replace(INVISIBLE, "").replace(SPACES, " ")
        // "(בגרמנית: Theodor Herzl; 2 במאי 1860 – 3 ביולי 1904)": a name in other letters says nothing aloud, and the
        // years stay.
        said = PARENTHESES.replace(said) { match ->
            match.value.drop(1).dropLast(1).split(';')
                .filterNot { part -> part.any { it.isLetter() && it !in 'א'..'ת' } }
                .filterNot { it.isBlank() || LISTEN.matches(it.trim()) }
                .joinToString(";").trim()
                .let { if (it.isEmpty()) " " else "($it)" }
        }
        return said
            .replace(NOTE, "")
            .replace(SPACES, " ")
            .replace(EMPTY_PARENTHESES, "")
            .replace(COMMAS, ",")
            .replace(SPACE_BEFORE, "$1")
            .replace(SPACE_AFTER, "$1")
            .replace(SPACES, " ")
            .trim(' ', ',')
    }

    private fun percentDecoded(path: String): String {
        if ('%' !in path) return path
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < path.length) {
            val code = if (path[i] == '%') path.substring(i + 1, minOf(i + 3, path.length)).toIntOrNull(16) else null
            if (code != null && i + 2 < path.length) {
                bytes.write(code)
                i += 3
            } else {
                val end = if (path[i].isHighSurrogate()) minOf(i + 2, path.length) else i + 1
                bytes.write(path.substring(i, end).toByteArray())
                i = end
            }
        }
        return bytes.toByteArray().decodeToString()
    }

    /** The name of a recording of how a name is said. */
    private val LISTEN = Regex("ל?האזנה( כאן)?")
    private const val REFRESH = "[ריענון]"
    private const val FIRST_FEW = 5
    private const val INFOBOX = "infobox"
    private const val SHORTEST = 2
    private const val MAX_PARAGRAPHS = 400
    private const val LONGEST_LIST = 300
    private const val AND_MORE = " ועוד"
    private const val MAX_FACTS = 60
    private const val MAX_MEANINGS = 60

    private val ENDS_LIST = setOf("p", "h2", "h3")
    private val SKIPPED = setOf(
        "script", "style", "table", "figure", "sup", "noscript", "audio", "video", "header", "footer", "nav", "gallery",
        "details", "math", "blockquote",
    )
    private val SKIPPED_CLASSES = setOf(
        "hatnote", "catlinks", "navbox", "metadata", "reference", "mw-ref", "zim-footer", "noprint", "thumb", "gallery",
        "mw-editsection", "toc", "ambox", "mw-references-wrap", "mw-empty-elt",
    )
    private val LAST_HEADINGS = setOf(
        "ראו גם", "לקריאה נוספת", "קישורים חיצוניים", "הערות שוליים", "ביאורים", "מקורות", "References", "See also",
        "External links", "Notes",
    )
    private val DISAMBIGUATION = Regex(
        "\"wgCategories\":\\[[^\\]]*\"((דפי )?פירושונים|(All d|D)isambiguation pages)[^\\]]*\\]" +
            "|class=\"([^\"]*\\s)?(disambig|dmbox)[^\"]*\"",
    )
    private val HIDDEN = Regex("""display\s*:\s*none""")
    private val INVISIBLE = Regex("[\u00AD\u034F\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF]")

    /** With others inside them: "(ברוסית: Россия, בליטון (רו'): Rossiya)". */
    private val PARENTHESES = Regex("""\((?:[^()]|\([^()]{0,200}\)){0,600}\)""")
    private val NOTE = Regex("""\[\s*(\d{1,3}|[א-ת]{1,2}|דרוש מקור|דרושה הבהרה)\s*]""")
    private val EMPTY_PARENTHESES = Regex("""\(\s*[,;:–-]?\s*\)""")
    private val COMMAS = Regex(""",(\s*,)+""")
    private val SPACE_BEFORE = Regex("""\s+([,.;:!?)])""")
    private val SPACE_AFTER = Regex("""(\()\s+""")
    private val SPACES = Regex("""[\s\u00A0]+""")
}
