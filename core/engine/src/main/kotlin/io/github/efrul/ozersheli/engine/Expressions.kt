package io.github.efrul.ozersheli.engine

/** A condition that could not be parsed. [position] is the 0-based offset in the text. */
class ExpressionException(message: String, val position: Int) : Exception(message)

/**
 * The safe condition language of plans and `steps[].if` (docs/skills-system/plan-ir.md §4): paths (`s1.found`,
 * `trigger.app`), strings, numbers, `true`/`false`/`null`, lists, `== != < <= > >= && || !`, `not(...)`, `in [...]`
 * and parentheses. No calls, no reflection, no scripting: an [Expression] can only read the [Scope].
 *
 * Precedence, lowest first: `||`, `&&`, comparison and `in`, then `!x` and `not(x)` on one operand.
 */
class Expression private constructor(val text: String, private val root: Node) {
    /** Every path the expression reads, such as `[s1, found]`. */
    val paths: List<List<String>> = buildList { collect(root, this) }

    /** First segments of [paths]: the names the expression needs in scope. */
    val references: Set<String> get() = paths.map { it.first() }.toSet()

    fun evaluate(scope: Scope): Any? = eval(root, scope)

    /** The truth value of the expression ([Values.truthy]). */
    fun test(scope: Scope): Boolean = Values.truthy(evaluate(scope))

    /**
     * [test] before the values that [unknown] names are there (the answers of steps that did not run): true or false
     * when it is so whatever they will be, and null when it depends on them.
     */
    fun test(scope: Scope, unknown: Set<String>): Boolean? = truth(root, scope, unknown)

    override fun toString(): String = text

    private sealed interface Node

    private data class Literal(val value: Any?) : Node

    private data class PathNode(val parts: List<String>) : Node

    private data class ListNode(val items: List<Node>) : Node

    private data class NotNode(val operand: Node) : Node

    private data class AndNode(val left: Node, val right: Node) : Node

    private data class OrNode(val left: Node, val right: Node) : Node

    private data class Compare(val op: String, val left: Node, val right: Node) : Node

    private data class InNode(val item: Node, val container: Node) : Node

    private fun collect(node: Node, into: MutableList<List<String>>) {
        when (node) {
            is PathNode -> into += node.parts
            is ListNode -> node.items.forEach { collect(it, into) }
            is NotNode -> collect(node.operand, into)
            is AndNode -> collect(node.left, into).also { collect(node.right, into) }
            is OrNode -> collect(node.left, into).also { collect(node.right, into) }
            is Compare -> collect(node.left, into).also { collect(node.right, into) }
            is InNode -> collect(node.item, into).also { collect(node.container, into) }
            is Literal -> Unit
        }
    }

    private fun eval(node: Node, scope: Scope): Any? = when (node) {
        is Literal -> node.value
        is PathNode -> scope.lookup(node.parts)
        is ListNode -> node.items.map { eval(it, scope) }
        is NotNode -> !Values.truthy(eval(node.operand, scope))
        is AndNode -> Values.truthy(eval(node.left, scope)) && Values.truthy(eval(node.right, scope))
        is OrNode -> Values.truthy(eval(node.left, scope)) || Values.truthy(eval(node.right, scope))
        is Compare -> compare(node.op, eval(node.left, scope), eval(node.right, scope))
        is InNode -> contains(eval(node.container, scope), eval(node.item, scope))
    }

    private fun truth(node: Node, scope: Scope, unknown: Set<String>): Boolean? = when (node) {
        is NotNode -> truth(node.operand, scope, unknown)?.not()

        is AndNode -> {
            val sides = listOf(truth(node.left, scope, unknown), truth(node.right, scope, unknown))
            if (false in sides) false else true.takeIf { null !in sides }
        }

        is OrNode -> {
            val sides = listOf(truth(node.left, scope, unknown), truth(node.right, scope, unknown))
            if (true in sides) true else false.takeIf { null !in sides }
        }

        else -> {
            val paths = buildList { collect(node, this) }
            if (paths.any { it.first() in unknown }) null else Values.truthy(eval(node, scope))
        }
    }

    private fun compare(op: String, a: Any?, b: Any?): Boolean = when (op) {
        "==" -> Values.equal(a, b)

        "!=" -> !Values.equal(a, b)

        else -> {
            val c = Values.compare(a, b)
            c != null &&
                when (op) {
                    "<" -> c < 0
                    "<=" -> c <= 0
                    ">" -> c > 0
                    else -> c >= 0
                }
        }
    }

    private fun contains(container: Any?, item: Any?): Boolean = when (container) {
        is Collection<*> -> container.any { Values.equal(it, item) }
        is Map<*, *> -> container.containsKey(Values.text(item))
        is String -> item != null && container.contains(Values.text(item))
        else -> false
    }

    private enum class Kind { IDENT, NUMBER, STRING, OP, END }

    private class Token(val kind: Kind, val text: String, val position: Int, val value: Any? = null)

    private class Parser(private val source: String) {
        private val tokens = tokenize()
        private var index = 0

        private val current: Token get() = tokens[index]

        fun parse(): Node {
            if (current.kind == Kind.END) throw ExpressionException("the condition is empty", 0)
            val node = parseOr()
            if (current.kind != Kind.END) throw ExpressionException("unexpected '${current.text}'", current.position)
            return node
        }

        private fun isOp(text: String): Boolean = current.kind == Kind.OP && current.text == text

        private fun isWord(text: String): Boolean = current.kind == Kind.IDENT && current.text == text

        private fun expectOp(text: String) {
            if (!isOp(text)) throw ExpressionException("expected '$text' but found '${current.text}'", current.position)
            index++
        }

        private fun parseOr(): Node {
            var left = parseAnd()
            while (isOp("||") || isWord("or")) {
                index++
                left = OrNode(left, parseAnd())
            }
            return left
        }

        private fun parseAnd(): Node {
            var left = parseComparison()
            while (isOp("&&") || isWord("and")) {
                index++
                left = AndNode(left, parseComparison())
            }
            return left
        }

        private fun parseComparison(): Node = parseComparisonTail(parseUnary())

        /** `!x` and `not(x)` apply to one operand, as in Kotlin: `!a == b` is `(!a) == b`. */
        private fun parseUnary(): Node {
            if (isOp("!")) {
                index++
                return NotNode(parseUnary())
            }
            if (isWord("not") && tokens.getOrNull(index + 1)?.text == "(") {
                index++
                expectOp("(")
                val inner = parseOr()
                expectOp(")")
                return NotNode(inner)
            }
            return parsePrimary()
        }

        private fun parseComparisonTail(left: Node): Node {
            if (current.kind == Kind.OP && current.text in COMPARISONS) {
                val op = current.text
                index++
                return Compare(op, left, parseUnary())
            }
            if (isWord("in")) {
                index++
                return InNode(left, parseUnary())
            }
            return left
        }

        private fun parsePrimary(): Node {
            val token = current
            return when {
                token.kind == Kind.NUMBER || token.kind == Kind.STRING -> {
                    index++
                    Literal(token.value)
                }

                token.kind == Kind.OP && token.text == "(" -> {
                    index++
                    val inner = parseOr()
                    expectOp(")")
                    inner
                }

                token.kind == Kind.OP && token.text == "[" -> parseList()

                token.kind == Kind.IDENT -> parseWordOrPath()

                token.kind == Kind.END -> throw ExpressionException("the condition ends too early", token.position)

                else -> throw ExpressionException("unexpected '${token.text}'", token.position)
            }
        }

        private fun parseList(): Node {
            expectOp("[")
            val items = mutableListOf<Node>()
            if (!isOp("]")) {
                items += parseOr()
                while (isOp(",")) {
                    index++
                    items += parseOr()
                }
            }
            expectOp("]")
            return ListNode(items)
        }

        private fun parseWordOrPath(): Node {
            val token = current
            index++
            when (token.text) {
                "true" -> return Literal(true)
                "false" -> return Literal(false)
                "null" -> return Literal(null)
                in KEYWORDS -> throw ExpressionException("unexpected '${token.text}'", token.position)
            }
            val parts = mutableListOf(token.text)
            while (isOp(".")) {
                index++
                val part = current
                if (part.kind != Kind.IDENT && !(part.kind == Kind.NUMBER && part.text.all { it.isDigit() })) {
                    throw ExpressionException("expected a field name after '.'", part.position)
                }
                parts += part.text
                index++
            }
            return PathNode(parts)
        }

        private fun tokenize(): List<Token> {
            val out = mutableListOf<Token>()
            var i = 0
            while (i < source.length) {
                val c = source[i]
                when {
                    c.isWhitespace() -> i++

                    c == '"' || c == '\'' || c == '“' || c == '”' -> i = string(i, out)

                    c.isDigit() || isNegativeNumber(i, out) -> i = number(i, out)

                    c.isLetter() || c == '_' -> {
                        val start = i
                        while (i < source.length && (source[i].isLetterOrDigit() || source[i] == '_')) i++
                        out += Token(Kind.IDENT, source.substring(start, i), start)
                    }

                    else -> {
                        val op = OPERATORS.firstOrNull { source.startsWith(it, i) }
                            ?: throw ExpressionException("unexpected character '$c'", i)
                        out += Token(Kind.OP, op, i)
                        i += op.length
                    }
                }
            }
            out += Token(Kind.END, "end", source.length)
            return out
        }

        /** A minus sign starts a number only where a value is expected (not after a value: `a -1` is an error). */
        private fun isNegativeNumber(i: Int, out: List<Token>): Boolean {
            if (source[i] != '-' || source.getOrNull(i + 1)?.isDigit() != true) return false
            val last = out.lastOrNull() ?: return true
            return last.kind == Kind.OP && last.text != ")" && last.text != "]"
        }

        private fun number(start: Int, out: MutableList<Token>): Int {
            var i = start + 1
            while (i < source.length && (source[i].isDigit() || source[i] == '.')) i++
            // A path index such as `s1.items.0.name` is read as identifiers, not as a decimal number.
            if (out.lastOrNull()?.text == ".") {
                val digitsEnd = (start until i).firstOrNull { source[it] == '.' } ?: i
                val digits = source.substring(start, digitsEnd)
                out += Token(Kind.NUMBER, digits, start, digits.toLong())
                return digitsEnd
            }
            val text = source.substring(start, i)
            val value = text.toDoubleOrNull() ?: throw ExpressionException("'$text' is not a number", start)
            out += Token(Kind.NUMBER, text, start, Values.number(value))
            return i
        }

        private fun string(start: Int, out: MutableList<Token>): Int {
            val quote = source[start]
            val closing = if (quote == '“') '”' else quote
            val sb = StringBuilder()
            var i = start + 1
            while (i < source.length && source[i] != closing) {
                if (source[i] == '\\' && i + 1 < source.length) i++
                sb.append(source[i])
                i++
            }
            if (i >= source.length) throw ExpressionException("unclosed string", start)
            out += Token(Kind.STRING, source.substring(start, i + 1), start, sb.toString())
            return i + 1
        }
    }

    companion object {
        private val OPERATORS = listOf("==", "!=", "<=", ">=", "&&", "||", "<", ">", "!", "(", ")", "[", "]", ",", ".")
        private val COMPARISONS = setOf("==", "!=", "<", "<=", ">", ">=")
        private val KEYWORDS = setOf("and", "or", "not", "in")

        /** Parses [text]; throws [ExpressionException] with the position of the first problem. */
        fun parse(text: String): Expression = Expression(text, Parser(text).parse())

        /** The problem with [text], or null when it parses. */
        fun check(text: String): ExpressionException? = try {
            parse(text)
            null
        } catch (e: ExpressionException) {
            e
        }
    }
}
