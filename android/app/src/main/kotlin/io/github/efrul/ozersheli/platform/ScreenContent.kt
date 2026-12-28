package io.github.efrul.ozersheli.platform

import android.app.assist.AssistStructure
import android.graphics.Bitmap

/**
 * The text of the screen the assistant was opened over (docs/platform/assistant.md §4.5): what Android hands the
 * session in `onHandleAssist`, when "use text from screen" is on in the phone's assistant settings. Kept in memory
 * only, for the open window: the session forgets it when the window closes. `screen.read` reads it.
 */
class ScreenContent {
    @Volatile
    var text: String? = null
        private set

    /**
     * The screenshot of that screen, from `onHandleScreenshot`, when "use screenshot" is on in the phone's assistant
     * settings (U65). In memory only, like [text], until `screen.capture` saves it or the window closes.
     */
    @Volatile
    var screenshot: Bitmap? = null
        private set

    /** What is kept goes on to the activity that the window opens in its place ([handOver]). */
    @Volatile
    private var handedOver = false

    /**
     * The window closed, or the look ended. Android gives the text and the picture apart, in any order, so half of a
     * screen that nobody asks about any more can still come, and is not kept. [open] ends that.
     */
    @Volatile
    private var closed = false

    /** A session of the assistant opened, and Android gives it the screen that is under it now. */
    fun open() {
        clear()
        closed = false
    }

    /** The text of a screen, or null for one that has none. */
    fun update(text: String?) {
        if (!closed) this.text = text?.takeIf { it.isNotBlank() }
    }

    fun update(screenshot: Bitmap?) {
        if (!closed) this.screenshot = screenshot
    }

    /** The window closes, and its activity goes on with the same conversation: about the same screen. */
    fun handOver() {
        handedOver = true
    }

    /** The activity closed: what was handed to it goes too, and not what a window opened since then got. */
    fun clearHandedOver() {
        if (handedOver) close()
    }

    /** Forgets the screen, with what is still on its way of it. */
    fun close() {
        closed = true
        clear()
    }

    private fun clear() {
        handedOver = false
        text = null
        screenshot = null
    }

    companion object {
        /** The most text kept from one screen: enough to read aloud, not a whole document. */
        const val MAX_CHARS = 2_000

        /** Built once: [join] uses it for every line of the screen, on the main thread, as the window opens. */
        private val SPACES = Regex("\\s+")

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
                val clean = line.replace(SPACES, " ").trim()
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

        // A street word, the street's name (one to four words), a house number, and maybe ", city" after it.
        private val ADDRESS = Regex(
            """(?<![א-ת])[בל]?((?:רחוב|רח['׳]|שדרות|שד['׳]|דרך|סמטת|כיכר)\s+[א-ת"׳'-]+(?:\s+[א-ת"׳'-]+){0,3}""" +
                """\s+\d{1,4}[א-ת]?(?:\s*,\s*(?!קומה|דירה|כניסה)[א-ת][א-ת-]*(?:\s+[א-ת][א-ת-]*){0,2})?)""",
        )

        /**
         * Street addresses in [text] ("רחוב הרצל 12, רמת גן"), first seen first, at most [limit] (U33). Only an address
         * that starts with a street word, so that "קו 71" or "בעוד 5 דקות" is not one.
         */
        fun addresses(text: String, limit: Int = 2): List<String> = ADDRESS.findAll(text)
            .map { it.groupValues[1].replace(SPACES, " ").trim().trimEnd(',') }
            .distinct()
            .take(limit)
            .toList()

        /** The shortest line that says something: a clock ("08:31") or a word or two ("היום") does not. */
        private const val MIN_GIST = 12
        private const val MAX_GIST = 80

        /**
         * What a reminder "על זה" is about (U33): the last line of [text] long enough to say something, such as a
         * chat's latest message, cut at [MAX_GIST] characters; null when there is none.
         */
        fun gist(text: String): String? = text.lines()
            .map { it.trim() }
            .lastOrNull { line -> line.length >= MIN_GIST && line.any { it in 'א'..'ת' || it.isLetter() } }
            ?.let { if (it.length <= MAX_GIST) it else it.take(MAX_GIST).substringBeforeLast(' ') + "…" }

        /** "0501234567" as it is said and shown: "050-1234567", or "02-1234567" for a two-digit area code. */
        fun display(number: String): String = when {
            number.length == 10 -> number.take(3) + "-" + number.drop(3)
            number.length == 9 -> number.take(2) + "-" + number.drop(2)
            else -> number
        }
    }
}
