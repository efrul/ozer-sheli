package io.github.efrul.ozersheli.platform

import android.app.assist.AssistStructure

/**
 * The text of the screen the assistant was opened over (docs/platform/assistant.md §4.5): what Android hands the
 * session in `onHandleAssist`, when "use text from screen" is on in the phone's assistant settings. Kept in memory
 * only, for the open window: the session clears it when the window closes. `screen.read` reads it.
 */
class ScreenContent {
    @Volatile
    var text: String? = null
        private set

    fun update(text: String?) {
        this.text = text?.takeIf { it.isNotBlank() }
    }

    fun clear() {
        text = null
    }

    companion object {
        /** The most text kept from one screen: enough to read aloud, not a whole document. */
        const val MAX_CHARS = 2_000

        /** The visible text of [structure], line by line in view order, each line once. */
        fun textOf(structure: AssistStructure): String {
            val lines = ArrayList<String>()
            for (w in 0 until structure.windowNodeCount) {
                val window = structure.getWindowNodeAt(w)
                collect(window.rootViewNode, lines)
            }
            return join(lines)
        }

        private fun collect(node: AssistStructure.ViewNode, out: MutableList<String>) {
            node.text?.toString()?.let(out::add)
            for (i in 0 until node.childCount) collect(node.getChildAt(i), out)
        }

        /** [lines] trimmed, without blanks and repeats, joined by newlines and cut at [MAX_CHARS]. */
        fun join(lines: List<String>): String {
            val seen = LinkedHashSet<String>()
            for (line in lines) {
                val clean = line.replace(Regex("\\s+"), " ").trim()
                if (clean.isNotEmpty()) seen += clean
            }
            val all = seen.joinToString("\n")
            return if (all.length <= MAX_CHARS) all else all.take(MAX_CHARS).substringBeforeLast('\n')
        }

        private val PHONE = Regex("""(?<![\d+])(?:\+972[-\s]?|0)(?:5\d|7\d|[23489])(?:[-\s]?\d){7}(?!\d)""")

        /** Israeli phone numbers in [text], as digits ("0501234567"), first seen first, at most [limit]. */
        fun phoneNumbers(text: String, limit: Int = 2): List<String> = PHONE.findAll(text)
            .map { m -> m.value.filter(Char::isDigit).let { if (it.startsWith("972")) "0" + it.drop(3) else it } }
            .distinct()
            .take(limit)
            .toList()

        /** "0501234567" as it is said and shown: "050-1234567", or "02-1234567" for a two-digit area code. */
        fun display(number: String): String = when {
            number.length == 10 -> number.take(3) + "-" + number.drop(3)
            number.length == 9 -> number.take(2) + "-" + number.drop(2)
            else -> number
        }
    }
}
