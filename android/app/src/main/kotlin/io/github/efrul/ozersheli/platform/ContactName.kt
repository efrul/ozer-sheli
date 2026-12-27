package io.github.efrul.ozersheli.platform

/**
 * A contact's name as the assistant says and writes it. People put a mark before a name (".דני", "- עבודה") so that it
 * sorts first or stands out in the contacts app. Aloud it is noise, and "ל-.דני" is not how anyone writes it.
 */
object ContactName {
    /** [name] without the marks before it, nor characters that are not seen, such as the direction marks around it. A name that is only marks, or a number ("*100", "+972…"), stays as it is. */
    fun said(name: String): String {
        val rest = name.dropWhile {
            it.isWhitespace() || it in MARKS ||
                Character.getType(it) == Character.FORMAT.toInt()
        }
        return if (rest.firstOrNull()?.isLetter() == true) rest.trimEnd() else name
    }

    // Not quotation marks or parentheses: those have a pair later in the name.
    private const val MARKS = ".,-–—־_*~!?;:|/\\•·#=+^<>…"
}
