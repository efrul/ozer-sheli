package io.github.efrul.ozersheli.skills

/**
 * Static checks of ozer-sentences/1 templates (docs/nlu/stage1-rules.md §2) without compiling them: balanced
 * `( )` and `[ ]`, slot names, and the `~verb`, `<rule>` and `{slot}` references. Matching is core:nlu's job.
 */
object SentenceSyntax {
    /**
     * @property slots slot names in order of appearance.
     * @property heads for each slot that starts with given words, "{title:event_noun}": its name and the rule's.
     * @property counted the slots with a number of digits, "{code:4-6}".
     * @property minimalPathSlots when some way through the template needs no literal word, verb or rule: the slots on
     *   that way (empty when the template can match empty input); null otherwise.
     * @property mustBeSaid whether a slot or a rule is marked as one that must be said (`{slot!}`, `<rule!>`).
     */
    class Analysis(
        val slots: List<String>,
        val verbs: List<String>,
        val rules: List<String>,
        val errors: List<String>,
        val warnings: List<String>,
        val minimalPathSlots: List<String>?,
        val mustBeSaid: Boolean,
        val heads: List<Pair<String, String>> = emptyList(),
        val counted: List<String> = emptyList(),
    )

    private sealed interface Node

    private class Seq(val items: List<Node>) : Node

    private class Alt(val options: List<Seq>, val optional: Boolean) : Node

    private class Word(val text: String) : Node

    private class Slot(val name: String, val head: String?) : Node

    private class Verb(val name: String) : Node

    private class Rule(val name: String) : Node

    private const val SPECIAL = "()[]{}|<>~"
    private const val SAID = "!"

    /** How many digits a number has: "4", "4-6". */
    private val DIGITS = Regex("\\d{1,2}(-\\d{1,2})?")

    fun analyze(template: String): Analysis {
        val parser = Parser(template)
        val root = parser.parseTop()
        val slots = mutableListOf<String>()
        val verbs = mutableListOf<String>()
        val rules = mutableListOf<String>()
        collect(root, slots, verbs, rules)
        val (literals, pathSlots) = minimal(root)
        val lone = if (literals == 0) pathSlots else null
        return Analysis(
            slots, verbs, rules, parser.errors, parser.warnings, lone, parser.mustBeSaid, parser.heads, parser.counted,
        )
    }

    private fun collect(
        node: Node,
        slots: MutableList<String>,
        verbs: MutableList<String>,
        rules: MutableList<String>,
    ) {
        when (node) {
            is Seq -> node.items.forEach { collect(it, slots, verbs, rules) }
            is Alt -> node.options.forEach { collect(it, slots, verbs, rules) }
            is Slot -> slots += node.name
            is Verb -> verbs += node.name
            is Rule -> rules += node.name
            is Word -> Unit
        }
    }

    /** Fewest literal tokens (words, verbs, rules) on any way through [node], with the slots on that way. */
    private fun minimal(node: Node): Pair<Int, List<String>> = when (node) {
        is Word, is Verb, is Rule -> 1 to emptyList()

        is Slot -> if (node.head == null) 0 to listOf(node.name) else 1 to emptyList()

        is Seq ->
            node.items.map { minimal(it) }.fold(0 to emptyList()) { acc, (n, s) ->
                (acc.first + n) to
                    (acc.second + s)
            }

        is Alt -> {
            val options = node.options.map { minimal(it) }
            val best = options.minWithOrNull(compareBy({ it.first }, { -it.second.size })) ?: (0 to emptyList())
            if (node.optional) 0 to emptyList() else best
        }
    }

    private class Parser(private val text: String) {
        private var pos = 0
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val heads = mutableListOf<Pair<String, String>>()
        val counted = mutableListOf<String>()
        var mustBeSaid = false
            private set

        fun parseTop(): Node {
            val options = mutableListOf(parseSeq())
            var topLevelBar = false
            while (pos < text.length && text[pos] == '|') {
                topLevelBar = true
                pos++
                options += parseSeq()
            }
            while (pos < text.length) {
                // An unexpected closer stopped the sequence.
                errors += "unexpected '${text[pos]}' at position ${pos + 1}"
                pos++
                options += parseSeq()
            }
            if (topLevelBar) warnings += "'|' outside a group: put alternatives inside ( ) or [ ]"
            return if (options.size == 1) options[0] else Alt(options, optional = false)
        }

        private fun parseSeq(): Seq {
            val items = mutableListOf<Node>()
            while (pos < text.length) {
                val c = text[pos]
                when {
                    // The caller decides whether the closer is the expected one.
                    c == '|' || c == ')' || c == ']' -> return Seq(items)

                    c.isWhitespace() -> pos++

                    c == '(' || c == '[' -> items += parseGroup(c)

                    c == '{' -> parseSlot()?.let { items += it }

                    c == '~' -> parseVerb()?.let { items += it }

                    c == '<' -> parseRule()?.let { items += it }

                    c == '}' || c == '>' -> {
                        errors += "unexpected '$c' at position ${pos + 1}"
                        pos++
                    }

                    else -> items += parseWord()
                }
            }
            return Seq(items)
        }

        private fun parseGroup(open: Char): Node {
            val start = pos
            val close = if (open == '(') ')' else ']'
            pos++
            val options = mutableListOf(parseSeq())
            while (pos < text.length && text[pos] == '|') {
                pos++
                options += parseSeq()
            }
            when {
                pos >= text.length -> errors += "'$open' at position ${start + 1} is not closed"

                text[pos] != close -> {
                    errors += "'$open' at position ${start + 1} is closed by '${text[pos]}'"
                    pos++
                }

                else -> pos++
            }
            if (options.all { it.items.isEmpty() }) {
                warnings += "empty group '$open$close' at position ${start + 1}"
            } else if (open == '(' && options.any { it.items.isEmpty() }) {
                warnings += "empty alternative in '(...)' at position ${start + 1}; use [...] for optional words"
            }
            return Alt(options, optional = open == '[')
        }

        private fun parseSlot(): Node? {
            val start = pos
            val end = text.indexOf('}', start + 1)
            if (end < 0) {
                errors += "'{' at position ${start + 1} is not closed"
                pos = text.length
                return null
            }
            val body = unmarked(text.substring(start + 1, end).trim())
            val name = body.substringBefore(':')
            val head = if (':' in body) body.substringAfter(':') else null
            pos = end + 1
            if (PackPatterns.NAME.matches(name) && head != null && DIGITS.matches(head)) {
                val ends = head.split('-').map { it.toInt() }
                if (ends.first() < 1 || ends.first() > ends.last()) {
                    errors += "invalid number of digits '{$body}' at position ${start + 1}"
                }
                counted += name
                return Slot(name, null)
            }
            if (!PackPatterns.NAME.matches(name) || head?.let { PackPatterns.NAME.matches(it) } == false) {
                errors += "invalid slot name '{$body}' at position ${start + 1}"
                return null
            }
            if (head != null) heads += name to head
            return Slot(name, head)
        }

        private fun parseVerb(): Node? {
            val start = pos
            pos++
            val name = readName()
            if (name.isEmpty()) {
                errors += "'~' at position ${start + 1} must be followed by a verb name"
                return null
            }
            return Verb(name)
        }

        private fun parseRule(): Node? {
            val start = pos
            val end = text.indexOf('>', start + 1)
            if (end < 0) {
                errors += "'<' at position ${start + 1} is not closed"
                pos = text.length
                return null
            }
            val name = unmarked(text.substring(start + 1, end).trim())
            pos = end + 1
            if (name.isEmpty() || !PackPatterns.NAME.matches(name)) {
                errors += "invalid rule reference '<$name>' at position ${start + 1}"
                return null
            }
            return Rule(name)
        }

        /** [written] without the "!" of what must be said. */
        private fun unmarked(written: String): String {
            if (!written.endsWith(SAID)) return written
            mustBeSaid = true
            return written.removeSuffix(SAID)
        }

        private fun readName(): String {
            val start = pos
            while (pos < text.length && (text[pos].isLetterOrDigit() || text[pos] == '_') && text[pos].code < 128) pos++
            return text.substring(start, pos)
        }

        private fun parseWord(): Node {
            val start = pos
            while (pos < text.length && !text[pos].isWhitespace() && text[pos] !in SPECIAL) pos++
            return Word(text.substring(start, pos))
        }
    }
}
