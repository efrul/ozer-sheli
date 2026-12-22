package io.github.efrul.ozersheli.nlu.slots

/** Words that ask something ("מתי", "באיזה", "יש"), as keys. */
internal object QuestionWords {
    /** Words that ask wherever they stand in a request ("קו 5 לירושלים מתי יוצא"). */
    private val anywhere = SlotWords.keys(
        "מתי", "ממתי", "איך", "כיצד", "איזה", "איזו", "אילו", "באיזה", "באיזו", "באילו", "כמה", "בכמה", "מה", "איפה",
        "היכן", "לאן", "מאיפה", "למה", "מדוע", "האם",
    )

    /** Words that ask only when a request starts with them: "יש פקקים", but "מי הבאר" is a place. */
    private val atStart = anywhere + SlotWords.keys("יש", "מי", "מהו", "מהי")

    /** Whether a request that starts with [key] asks something. */
    fun starts(key: String): Boolean = key in atStart

    /** Whether [key] asks something also in the middle of a request. */
    fun asks(key: String): Boolean = key in anywhere
}
