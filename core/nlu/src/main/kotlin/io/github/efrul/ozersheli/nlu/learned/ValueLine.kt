package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer

/**
 * A request for [tool], and the words in it that are its free text of [type], for [ValueLearner]. With no [value] the
 * request says none: that is learned too.
 *
 * @property exact whether [value] starts where the text does. Else it may hold a letter that is no part of it ("לסבתא").
 */
data class ValueLine(
    val text: String,
    val tool: String,
    val type: SlotType,
    val value: String?,
    val exact: Boolean = true,
) {
    companion object {
        /** The types of values that no parser finds by their words, and that are therefore learned. */
        val TYPES = listOf(SlotType.TEXT, SlotType.CONTACT, SlotType.PLACE)

        /**
         * The slots of a tool that are looked for: by type, the only one that it must have. Of two ("מחיפה לתל אביב")
         * nothing says which is which, and one that the device knows by name needs no guess.
         */
        fun slots(slots: Map<String, SlotSpec>): Map<SlotType, String> = slots.entries
            .filter { (_, spec) -> spec.type in TYPES && spec.required && spec.known == null }
            .groupBy({ (_, spec) -> spec.type }, { (name, _) -> name })
            .filterValues { it.size == 1 }
            .mapValues { (_, names) -> names.single() }

        /** The words of [text], as the layer reads them: its tokens, without punctuation. */
        internal fun words(text: String): List<String> =
            Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT }.map { it.text }
    }
}
