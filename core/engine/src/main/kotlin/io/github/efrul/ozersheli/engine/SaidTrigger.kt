package io.github.efrul.ozersheli.engine

/** Other words for what an automation waits for, before the request is read (docs/platform/automation.md §3.1). */
internal object SaidTrigger {
    /** A request that runs [length] after its trigger, and [rest]: the same request, when the trigger happens. */
    class After(val length: String, val rest: String)

    /**
     * The ways to read a while after something in [text]: "חמש דקות אחרי שאני יוצא מהבית תכבה וויפי" is "כשאני יוצא מהבית
     * תכבה וויפי" after "חמש דקות". The longest while is first.
     */
    fun after(text: String): List<After> {
        val words = text.trim().split(SPACES)
        val at = words.indexOfFirst { it in AFTER }
        val next = words.getOrNull(at + 1) ?: return emptyList()
        if (at < 1 || !next.startsWith("ש") || next.length <= SHORT || next in NOT_THAT) return emptyList()
        val clause = listOf("כ$next") + words.drop(at + 2)
        return (maxOf(0, at - LONGEST) until at).map { from ->
            After(words.subList(from, at).joinToString(" "), (words.take(from) + clause).joinToString(" "))
        }
    }

    /**
     * [text] with what is on or off in place of its pronoun: "אם הוויפי דלוק תכבה אותו" is to turn off "את הוויפי". The
     * same [text] when it says no such thing.
     */
    fun named(text: String): String {
        val on = ON.find(text) ?: return text
        val (thing, _, rest) = on.destructured
        return text.replaceRange(on.groups[REST]!!.range, rest.replaceFirst(IT, " את $thing"))
    }

    private val SPACES = Regex("\\s+")
    private val AFTER = setOf("אחרי", "לאחר")

    /** Words that start with a ש of their own, after which there is no clause: "שעה אחרי שבת". */
    private val NOT_THAT =
        setOf("שבת", "שקיעה", "שמונה", "שבע", "שתיים", "שלוש", "שעה", "שיחה", "שיעור", "שחרית", "שינה")
    private const val SHORT = 2
    private const val LONGEST = 5

    private const val REST = 3
    private val ON = Regex("(?:^|\\s)(?:ו|ש|כש)?(ה[א-ת׳']{3,}) (דלוק|דלוקה|פועל|פועלת|מופעל|כבוי|כבויה)(\\s.*)$")
    private val IT = Regex(" (אותו|אותה)(?=\\s|$)")
}
