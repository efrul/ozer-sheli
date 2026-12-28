package io.github.efrul.ozersheli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The regular expressions of everything that runs on the phone, by the rules of Android. Its engine (ICU) refuses some
 * that the computer accepts, a "}" that is not escaped first of all, and the app then crashes where no unit test can
 * see it. So the patterns are read from the sources: the text of each `Regex(…)`, with a value in it as the digit 1.
 */
class AndroidRegexTest {
    private data class Written(val line: Int, val pattern: String)

    @Test
    fun `Android accepts every regular expression of the app`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val written = listOf("core", "android").flatMap { modules ->
            File(root, modules).walk()
                .onEnter { it.name != "build" }
                .filter { it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath }
                .flatMap { file -> patterns(file.readText()).map { file.relativeTo(root).path to it } }
        }
        assertTrue("only ${written.size} patterns were found: does the test still read them?", written.size > 200)
        val refused = written.mapNotNull { (file, it) -> refusal(it.pattern)?.let { why -> "$file:${it.line}: $why" } }
        assertEquals("Android would crash on these", emptyList<String>(), refused)
    }

    @Test
    fun `what only Android refuses is found`() {
        val refused = listOf(
            """\{([A-Za-z_]*)}""", "a}", """\pL+""", "(?U)a", "(?iU:a)", "(?<=a+)b", "(?<!a*)b", "(?<=(a|b{2,}))c",
            """\b{g}""", """\b+""",
        )
        for (pattern in refused) {
            val byTheComputer = runCatching { Regex(pattern) }.getOrNull()
            assertNotNull("$pattern is refused there too", byTheComputer)
            assertNotNull(pattern, refusal(pattern))
        }
        val accepted = listOf(
            """\{([A-Za-z_]*)\}""", "a{2}b{2,}c{2,3}", "[a}]", "[^]}]", "[]}]", "[a[b}]}]", """\Qa}\E""",
            """\p{L}[\x{1F000}-\x{1FAFF}]""", "(?<=a{1,2})b", """(?<=(^|\s)[a+*]{1,2})-""", """(?<=\+)b+""", "(?i)a",
            "(?<name>a)+",
        )
        for (pattern in accepted) assertNull(pattern, refusal(pattern))
    }

    @Test
    fun `a pattern is read as it is written in the source`() {
        val source = """
            // Regex("a comment }")
            val a = Regex("\\d{1,2}\\}")
            /* Regex("another }") */
            val quote = '"'
            val b = text.replace(Regex(${Q}x${'$'}{names.joinToString("|") { "(it)" }}y"z$Q), " ")
            val c = Regex(
                "one" + // the first
                    "${'$'}two",
                RegexOption.IGNORE_CASE,
            )
            val d = "a+".toRegex()
            val e = setOf(RegexOption.COMMENTS, "not one }")
            val f = java.util.regex.Pattern.compile("f", FLAGS)
        """.trimIndent()
        val expected = listOf(
            Written(2, """\d{1,2}\}"""),
            Written(5, "x1y\"z"),
            Written(6, "one1"),
            Written(11, "a+"),
            Written(13, "f"),
        )
        assertEquals(expected, patterns(source))
    }

    /** Why Android would not compile [pattern], which the computer does, or null when it would. */
    private fun refusal(pattern: String): String? {
        var i = 0
        var classes = 0
        // For each parenthesis that is open, whether it is a look behind, or in one.
        val behind = ArrayDeque<Boolean>()
        while (i < pattern.length) {
            val rest = pattern.substring(i)
            when {
                rest.startsWith("\\Q") -> i = pattern.indexOf("\\E", i).takeIf { it >= 0 } ?: pattern.length

                rest[0] == '\\' -> {
                    val letter = rest[1]
                    val next = rest.getOrElse(2) { ' ' }
                    if (letter in "pP" && next != '{') return "$pattern: \\$letter without {}"
                    if (letter in "bB" && classes == 0 && next in "{+*") return "$pattern: \\$letter with $next"
                    // The braces of \p{L} and \x{5D0} are not of the pattern.
                    i += if (next == '{' && letter in "pPx") rest.indexOf('}') else 1
                }

                rest[0] == '[' -> {
                    classes++
                    // A "]" that is first is itself in the class.
                    if (rest.getOrNull(1) == '^') i++
                    if (pattern.getOrNull(i + 1) == ']') i++
                }

                classes > 0 -> if (rest[0] == ']') classes--

                rest[0] == '}' -> return "$pattern: a } that is not escaped"

                rest[0] == '(' -> {
                    if (FLAGS_U.find(rest) != null) return "$pattern: the flag U"
                    behind += behind.lastOrNull() == true || rest.startsWith("(?<=") || rest.startsWith("(?<!")
                }

                rest[0] == ')' -> behind.removeLastOrNull()

                rest[0] == '{' || rest[0] in "*+" -> {
                    val times = REPEAT.find(rest)?.value ?: return "$pattern: a { that is not escaped"
                    if (behind.lastOrNull() == true && (times.length == 1 || times.endsWith(",}"))) {
                        return "$pattern: a look behind with no limit"
                    }
                    i += times.length - 1
                }
            }
            i++
        }
        return null
    }

    /** The patterns that the Kotlin [source] compiles, by their order. */
    private fun patterns(source: String): List<Written> {
        val found = mutableListOf<Written>()
        var i = 0
        while (i < source.length) {
            val next = skipped(source, i)
            if (next > i) {
                i = next
                continue
            }
            val startsHere = source.getOrNull(i - 1)?.isJavaIdentifierPart() != true
            val call = if (startsHere) COMPILES.matchAt(source, i) else null
            when {
                call != null -> {
                    val (pattern, end) = argument(source, call.range.last + 1)
                    if (pattern != null) found += Written(lineOf(source, i), pattern)
                    i = end
                }

                source[i] == '"' -> {
                    val (text, end) = literal(source, i)
                    if (source.startsWith(".toRegex(", end)) found += Written(lineOf(source, i), text)
                    i = end
                }

                else -> i++
            }
        }
        return found
    }

    /** The text of the first argument, from [start] after its parenthesis, and where it ends. */
    private fun argument(source: String, start: Int): Pair<String?, Int> {
        val text = StringBuilder()
        var isText = false
        var depth = 0
        var i = start
        while (i < source.length) {
            val next = skipped(source, i)
            when {
                next > i -> i = next

                source[i] == '"' -> {
                    val (part, end) = literal(source, i)
                    if (depth == 0) text.append(part).also { isText = true }
                    i = end
                }

                source[i] in "([{" -> i++.also { depth++ }

                source[i] in ")]}" && depth > 0 -> i++.also { depth-- }

                source[i] == ')' || (source[i] == ',' && depth == 0) -> break

                else -> i++
            }
        }
        return text.toString().takeIf { isText } to i
    }

    /** What the string that starts at [start] holds, with "1" for each value in it, and where it ends. */
    private fun literal(source: String, start: Int): Pair<String, Int> {
        val raw = source.startsWith(Q, start)
        val quote = if (raw) Q else "\""
        val text = StringBuilder()
        var i = start + quote.length
        while (!source.startsWith(quote, i)) {
            when {
                source.startsWith("\${", i) -> {
                    i = afterBlock(source, i + 2)
                    text.append('1')
                }

                source[i] == '$' && source[i + 1].isJavaIdentifierStart() && source[i + 1] != '$' -> {
                    i++
                    while (source[i].isJavaIdentifierPart()) i++
                    text.append('1')
                }

                !raw && source[i] == '\\' -> {
                    val escape = source[i + 1]
                    if (escape == 'u') {
                        text.append(source.substring(i + 2, i + 6).toInt(16).toChar())
                        i += 6
                    } else {
                        text.append(ESCAPES[escape] ?: escape)
                        i += 2
                    }
                }

                else -> text.append(source[i++])
            }
        }
        i += quote.length
        // A quotation mark that is the last in a raw string: four of them end it.
        while (raw && source.getOrNull(i) == '"') text.append(source[i++])
        return text.toString() to i
    }

    /** The end of the braces that are open at [start], the strings in them included. */
    private fun afterBlock(source: String, start: Int): Int {
        var depth = 1
        var i = start
        while (depth > 0) {
            when (source[i]) {
                '"' -> i = literal(source, i).second - 1
                '{' -> depth++
                '}' -> depth--
            }
            i++
        }
        return i
    }

    /** The end of the comment or the character that starts at [start], or [start] itself. */
    private fun skipped(source: String, start: Int): Int = when {
        source.startsWith("//", start) -> source.indexOf('\n', start).takeIf { it >= 0 } ?: source.length
        source.startsWith("/*", start) -> source.indexOf("*/", start) + 2
        source[start] == '\'' -> source.indexOf('\'', start + if (source[start + 1] == '\\') 3 else 2) + 1
        else -> start
    }

    private fun lineOf(source: String, at: Int) = source.take(at).count { it == '\n' } + 1

    private companion object {
        const val Q = "\"\"\""
        val COMPILES = Regex("""(?:Regex|Pattern\.compile)\(""")
        val REPEAT = Regex("""^(?:[*+]|\{\d+(?:,\d*)?\})""")
        val FLAGS_U = Regex("""^\(\?[a-z]*U[a-zA-Z]*[:)-]""")
        val ESCAPES = mapOf('n' to '\n', 't' to '\t', 'r' to '\r', 'b' to '\b')
    }
}
