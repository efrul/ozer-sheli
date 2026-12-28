package io.github.efrul.ozersheli.nlu.template

/** One element of a parsed template. [pos] is its character index in the template. */
internal sealed interface Element {
    val pos: Int
}

/** Literal text without spaces or syntax characters ("שעון", "ב-", "ל"). Tokenized by the compiler. */
internal data class TextElement(val text: String, override val pos: Int) : Element

/** `(a|b c)` or `[a|b]`. An alternative may be empty ("(א|)"). */
internal data class GroupElement(
    val alternatives: List<SequenceElement>,
    val optional: Boolean,
    override val pos: Int,
) : Element

/**
 * `{name}`; `{name!}` when the value must be said ([said]); `{name:rule}` for a text whose first word is one of the words
 * of the rule [head]; `{name:4-6}` for a whole number of so many [digits].
 */
internal data class SlotElement(
    val name: String,
    override val pos: Int,
    val said: Boolean = false,
    val head: String? = null,
    val digits: IntRange? = null,
) : Element

/** `<name>`, or `<name!>` when the rule's words must be said ([said]). */
internal data class RuleElement(val name: String, override val pos: Int, val said: Boolean = false) : Element

/** `~name`. */
internal data class VerbElement(val name: String, override val pos: Int) : Element

/**
 * A sequence of elements. `glued[i]` is true when element `i + 1` follows element `i` without whitespace
 * ("ל{contact}", "ב(גוגל|יוטיוב)", "(ב|בתוך ה)פתקים"). [trailingSpace] is true when whitespace ends the sequence
 * ("(מ|מתוך ){of}": the second alternative is not glued to the slot).
 */
internal class SequenceElement(val elements: List<Element>, val glued: BooleanArray, val trailingSpace: Boolean) {
    val isEmpty: Boolean get() = elements.isEmpty()
}

/**
 * Parser for `ozer-sentences/1` templates (docs/nlu/stage1-rules.md §2): literals, `(a|b)`, `[a|b]`, `{slot}`,
 * `{slot:rule}`, `{slot:4-6}`, `<rule>` and `~verb`, and `{slot!}` and `<rule!>` for what must be said. Produces a syntax tree;
 * [TemplateCompiler] turns it into a matching graph.
 */
internal class TemplateParser private constructor(private val src: String) {
    private var i = 0

    private fun parseAll(): SequenceElement {
        val seq = parseSequence(topLevel = true)
        if (i < src.length) fail("unexpected '${src[i]}'")
        return seq
    }

    private fun parseSequence(topLevel: Boolean): SequenceElement {
        val elements = ArrayList<Element>()
        val glued = ArrayList<Boolean>()
        var space = true
        while (i < src.length) {
            val c = src[i]
            if (c.isWhitespace()) {
                space = true
                i++
                continue
            }
            if (c == '|' || c == ')' || c == ']') {
                if (topLevel) fail("unexpected '$c'")
                break
            }
            val element = when (c) {
                '(' -> parseGroup(')', optional = false)
                '[' -> parseGroup(']', optional = true)
                '{' -> parseReference('{', '}', "slot", ::slot)
                '<' -> parseReference('<', '>', "rule") { name, said, _ -> RuleElement(name, i, said) }
                '~' -> parseVerb()
                '}', '>' -> fail("unexpected '$c'")
                else -> parseText()
            }
            if (elements.isNotEmpty()) glued += !space
            elements += element
            space = false
        }
        glued += false
        return SequenceElement(elements, glued.toBooleanArray(), trailingSpace = space && elements.isNotEmpty())
    }

    private fun parseGroup(close: Char, optional: Boolean): GroupElement {
        val start = i
        i++ // ( or [
        val alternatives = ArrayList<SequenceElement>()
        while (true) {
            alternatives += parseSequence(topLevel = false)
            if (i >= src.length) fail("'${src[start]}' is never closed", start)
            val c = src[i]
            i++
            when (c) {
                '|' -> continue
                close -> break
                else -> fail("expected '$close' but found '$c'", i - 1)
            }
        }
        if (alternatives.all { it.isEmpty }) fail("empty group", start)
        return GroupElement(alternatives, optional, start)
    }

    /** A name in brackets, with or without the mark of what must be said. */
    private inline fun parseReference(
        open: Char,
        close: Char,
        what: String,
        element: (name: String, said: Boolean, start: Int) -> Element,
    ): Element {
        val start = i
        val written = parseName(open, close, what)
        val name = written.removeSuffix(SAID)
        if (name.isEmpty()) fail("empty $what name", start)
        return element(name, name != written, start)
    }

    /** `name` or `name:rule`, which were written in braces from [start]. */
    private fun slot(written: String, said: Boolean, start: Int): SlotElement {
        if (':' !in written) return SlotElement(written, i, said)
        val (name, head) = written.split(':', limit = 2)
        if (name.isEmpty()) fail("empty slot name", start)
        if (head.isEmpty() || ':' in head) fail("invalid rule '$head' of the slot '$name'", start)
        if (!head.first().isDigit()) return SlotElement(name, i, said, head)
        val digits = digits(head) ?: fail("invalid number of digits '$head' of the slot '$name'", start)
        return SlotElement(name, i, said, digits = digits)
    }

    private fun parseName(open: Char, close: Char, what: String): String {
        val start = i
        i++ // open
        val end = src.indexOf(close, i)
        if (end < 0) fail("'$open' is never closed", start)
        val name = src.substring(i, end)
        if (name.isEmpty()) fail("empty $what name", start)
        if (name.any { it.isWhitespace() || it in SPECIAL }) fail("invalid $what name '$name'", start)
        i = end + 1
        return name
    }

    private fun parseVerb(): VerbElement {
        val start = i
        i++ // ~
        val from = i
        while (i < src.length && (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '-' || src[i] == '.')) i++
        if (i == from) fail("'~' must be followed by a verb name", start)
        return VerbElement(src.substring(from, i), start)
    }

    private fun parseText(): TextElement {
        val start = i
        while (i < src.length && !src[i].isWhitespace() && src[i] !in SPECIAL) i++
        return TextElement(src.substring(start, i), start)
    }

    private fun fail(reason: String, position: Int = i): Nothing = throw TemplateSyntaxException(src, position, reason)

    companion object {
        private const val SPECIAL = "()[]{}<>|~"

        /** Ends the name of a slot or a rule that must be said. */
        private const val SAID = "!"

        /** How many digits "4" or "4-6" says, or null when it says no such thing. */
        fun digits(text: String): IntRange? {
            val ends = text.split('-').map { end -> end.toIntOrNull()?.takeIf { it > 0 } ?: return null }
            return (ends.first()..ends.last()).takeIf { ends.size <= 2 && !it.isEmpty() }
        }

        /** Parses [template]; throws [TemplateSyntaxException] on a syntax error. */
        fun parse(template: String): SequenceElement = TemplateParser(template).parseAll()
    }
}
