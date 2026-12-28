package io.github.efrul.ozersheli.cli

/**
 * How often the learned layer finds the free text of a request (docs/nlu/learned-layer.md §5): of the lines that expect
 * such a value of their tool, as if the tool was guessed and no sentence read them.
 *
 * @property right the value that the line expects.
 * @property wrong another one: the user would see it in the "did you mean".
 * @property misses what was not found, or was wrong, for `-v`.
 */
class ValueShares(val lines: Int, val right: Int, val wrong: Int, val misses: List<String>) {
    fun describe(): String =
        "$lines lines: found ${share(right)}, wrong ${share(wrong)}, asked for ${share(lines - right - wrong)}"

    private fun share(count: Int) = percent(100.0 * count / lines)
}
