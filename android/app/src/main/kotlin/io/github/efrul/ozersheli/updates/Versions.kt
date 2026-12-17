package io.github.efrul.ozersheli.updates

/**
 * A SemVer 2.0 version: app versions (docs/dev/release.md §1) and pack versions (pack-format.md §7). Build metadata
 * (`+…`) is dropped, because it takes no part in precedence.
 */
data class SemVer(val major: Int, val minor: Int, val patch: Int, val preRelease: List<String> = emptyList()) :
    Comparable<SemVer> {
    /** The release a pre-release leads to: `0.2.0-beta.1` → `0.2.0`. */
    fun release(): SemVer = copy(preRelease = emptyList())

    /** Precedence by SemVer §11: a pre-release is lower than its release; numeric identifiers sort below others. */
    override fun compareTo(other: SemVer): Int {
        val core = compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)
        if (core != 0) return core
        if (preRelease == other.preRelease) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1
        for (i in 0 until minOf(preRelease.size, other.preRelease.size)) {
            val order = compareIdentifiers(preRelease[i], other.preRelease[i])
            if (order != 0) return order
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    override fun toString(): String =
        "$major.$minor.$patch" + if (preRelease.isEmpty()) "" else preRelease.joinToString(".", prefix = "-")

    companion object {
        private val PATTERN = Regex(
            """v?(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+[0-9A-Za-z.-]+)?""",
        )

        /** The version in [text], or null when it is not SemVer (or a number does not fit an Int). */
        fun parse(text: String): SemVer? {
            val match = PATTERN.matchEntire(text.trim()) ?: return null
            val (major, minor, patch, pre) = match.destructured
            return SemVer(
                major.toIntOrNull() ?: return null,
                minor.toIntOrNull() ?: return null,
                patch.toIntOrNull() ?: return null,
                if (pre.isEmpty()) emptyList() else pre.split('.'),
            )
        }

        private fun compareIdentifiers(a: String, b: String): Int {
            val aNumber = a.takeIf { it.all(Char::isDigit) }?.toBigInteger()
            val bNumber = b.takeIf { it.all(Char::isDigit) }?.toBigInteger()
            return when {
                aNumber != null && bNumber != null -> aNumber.compareTo(bNumber)
                aNumber != null -> -1
                bNumber != null -> 1
                else -> a.compareTo(b)
            }
        }
    }
}

/**
 * Which copy of a pack is in use when the APK carries one and another was imported (docs/platform/updates.md §10):
 * the higher version, and on the same version the imported one. A version that does not read counts as the lowest.
 * The engine (`EngineFactory`) and the updates screen ([AndroidInstalledPacks]) both go by this.
 */
fun <T> copyInUse(copies: List<T>, version: (T) -> String, builtin: (T) -> Boolean): T =
    copies.maxWith(compareBy<T> { SemVer.parse(version(it)) }.thenBy { !builtin(it) })

/**
 * A pack's `engine` range (pack-format.md §7), such as `>=0.1.0` or `>=0.2.0 <1.0.0`: comparators separated by spaces
 * must all hold, and `||` separates alternatives. `^1.2.3`, `~1.2.3` and `*` are understood too. Anything else does
 * not parse, and a pack whose range does not parse is never offered (fail closed).
 */
class EngineRange private constructor(val text: String, private val alternatives: List<List<Comparator>>) {
    private enum class Op(val symbol: String) {
        GE(">="),
        LE("<="),
        GT(">"),
        LT("<"),
        EQ("="),
    }

    private data class Comparator(val op: Op, val version: SemVer) {
        fun test(candidate: SemVer): Boolean {
            val order = candidate.compareTo(version)
            return when (op) {
                Op.GE -> order >= 0
                Op.LE -> order <= 0
                Op.GT -> order > 0
                Op.LT -> order < 0
                Op.EQ -> order == 0
            }
        }
    }

    /** True when [version] satisfies the range. */
    operator fun contains(version: SemVer): Boolean = alternatives.any { set -> set.all { it.test(version) } }

    override fun toString(): String = text

    companion object {
        private val SPACE_AFTER_OPERATOR = Regex("""(>=|<=|>|<|=|\^|~)\s+""")
        private val WHITESPACE = Regex("""\s+""")

        /** The range in [text], or null when it does not parse. */
        fun parse(text: String): EngineRange? {
            if (text.isBlank()) return null
            val alternatives = text.split("||").map { alternative ->
                val tokens = alternative.trim().replace(SPACE_AFTER_OPERATOR, "$1").split(WHITESPACE)
                    .filter { it.isNotEmpty() }
                if (tokens.isEmpty()) return null
                tokens.flatMap { token -> comparators(token) ?: return null }
            }
            return EngineRange(text.trim(), alternatives)
        }

        private fun comparators(token: String): List<Comparator>? {
            if (token == "*" || token.equals("x", ignoreCase = true)) return emptyList()
            when (token.first()) {
                '^' -> {
                    val base = SemVer.parse(token.drop(1)) ?: return null
                    val upper = when {
                        base.major > 0 -> SemVer(base.major + 1, 0, 0)
                        base.minor > 0 -> SemVer(0, base.minor + 1, 0)
                        else -> SemVer(0, 0, base.patch + 1)
                    }
                    return listOf(Comparator(Op.GE, base), Comparator(Op.LT, upper))
                }

                '~' -> {
                    val base = SemVer.parse(token.drop(1)) ?: return null
                    return listOf(Comparator(Op.GE, base), Comparator(Op.LT, SemVer(base.major, base.minor + 1, 0)))
                }
            }
            val op = Op.entries.firstOrNull { token.startsWith(it.symbol) }
            val version = SemVer.parse(if (op == null) token else token.removePrefix(op.symbol)) ?: return null
            return listOf(Comparator(op ?: Op.EQ, version))
        }
    }
}
