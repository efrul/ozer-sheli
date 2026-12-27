package io.github.efrul.ozersheli.zim

/**
 * Walks the tags of a page. Only what the text of an article needs: it does not build a tree, does not run anything, and
 * takes what is broken as it comes.
 */
internal class HtmlWalker(private val html: String, private var at: Int = 0) {
    /** A tag, from `<` to `>`, with its attributes as they were written. */
    class Tag(val name: String, val closing: Boolean, private val attributes: String) {
        val classes: List<String> get() = attribute("class")?.split(' ').orEmpty()

        fun attribute(name: String): String? {
            var from = 0
            while (true) {
                val found = attributes.indexOf(name, from).takeIf { it >= 0 } ?: return null
                from = found + name.length
                val before = attributes.getOrNull(found - 1)
                if ((before != null && !before.isWhitespace()) || attributes.getOrNull(from) != '=') continue
                val quote = attributes.getOrNull(from + 1) ?: return null
                val quoted = quote == '"' || quote == '\''
                val start = if (quoted) from + 2 else from + 1
                val end = when {
                    quoted -> attributes.indexOf(quote, start)
                    else -> attributes.indexOfAny(charArrayOf(' ', '\n'), start)
                }
                return decode(attributes.substring(start, if (end < 0) attributes.length else end))
            }
        }
    }

    /** Calls [onText] for the text between tags and [onTag] for each tag, until the end or until [onTag] says false. */
    inline fun walk(onText: (String) -> Unit, onTag: (Tag) -> Boolean) {
        while (at < html.length) {
            val open = html.indexOf('<', at).let { if (it < 0) html.length else it }
            if (open > at) onText(decode(html.substring(at, open)))
            if (open == html.length) return
            at = open
            val tag = tag()
            if (tag == null) {
                // A "<" that opened nothing is a part of the text.
                if (at == open + 1) onText("<")
                continue
            }
            if (!onTag(tag)) return
        }
    }

    /** Passes everything until [tag], which was just read, closes, with the tags of its name inside it. */
    fun skip(tag: Tag) {
        if (tag.closing || tag.name in EMPTY) return
        if (tag.name in RAW) {
            at = html.indexOf("</${tag.name}", at, ignoreCase = true).let { if (it < 0) html.length else it }
            tag()
            return
        }
        var depth = 1
        while (depth > 0) {
            val open = html.indexOf('<', at)
            if (open < 0) {
                at = html.length
                return
            }
            at = open
            val inner = tag() ?: continue
            if (inner.name in RAW && !inner.closing) {
                skip(inner)
            } else if (inner.name == tag.name) {
                depth += if (inner.closing) -1 else 1
            }
        }
    }

    /** The tag at [at], which is moved after it; null for a comment and for a `<` that opens nothing. */
    fun tag(): Tag? {
        if (html.startsWith("<!--", at)) {
            at = html.indexOf("-->", at + 4).let { if (it < 0) html.length else it + 3 }
            return null
        }
        val closing = html.getOrNull(at + 1) == '/'
        val start = if (closing) at + 2 else at + 1
        var end = start
        while (end < html.length && html[end].isLetterOrDigit()) end++
        if (end == start) {
            // "<!DOCTYPE", or a loose "<" of the text.
            at = if (html.getOrNull(start) == '!') close(start) else at + 1
            return null
        }
        val name = html.substring(start, end).lowercase()
        val after = close(end)
        val tag = Tag(name, closing, html.substring(end, maxOf(end, after - 1)))
        at = after
        return tag
    }

    /** After the `>` that closes a tag; one inside a quoted attribute does not. */
    private fun close(from: Int): Int {
        var quote = ' '
        for (i in from until html.length) {
            val c = html[i]
            when {
                quote != ' ' -> if (c == quote) quote = ' '
                c == '"' || c == '\'' -> quote = c
                c == '>' -> return i + 1
            }
        }
        return html.length
    }

    companion object {
        private val EMPTY = setOf("br", "img", "hr", "input", "link", "meta", "wbr", "source", "track", "col", "area")
        private val RAW = setOf("script", "style")
        private val NAMED = mapOf(
            "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–",
            "mdash" to "—", "thinsp" to " ", "hellip" to "…", "rlm" to "", "lrm" to "", "times" to "×", "deg" to "°",
            "shy" to "", "zwnj" to "", "zwj" to "",
        )
        private val ENTITY = Regex("""&(#[xX][0-9a-fA-F]{1,6}|#\d{1,7}|[a-zA-Z]{2,8});""")

        /** [text] with its entities (`&quot;`, `&#39;`) as characters. */
        fun decode(text: String): String {
            if ('&' !in text) return text
            return ENTITY.replace(text) { match ->
                val name = match.groupValues[1]
                val code = when {
                    name.startsWith("#x", ignoreCase = true) -> name.drop(2).toInt(16)
                    name.startsWith("#") -> name.drop(1).toInt()
                    else -> return@replace NAMED[name] ?: match.value
                }
                if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""
            }
        }
    }
}
