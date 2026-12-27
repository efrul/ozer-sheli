package io.github.efrul.ozersheli.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Which row a few words pick ([RowChoice]), without the engine around it. */
class RowChoiceTest {
    @Test
    fun `what a title says in parentheses is a word of it`() {
        val rows = listOf("תות (פרי)", "תות (סדרת טלוויזיה)").map { ResultRow(it, request = "מה זה $it") }
        val open = RowChoice.of(Response.Done("לאיזו משמעות של תות הכוונה?", rows = rows), EngineFixtures.NOW)
        assertEquals("מה זה תות (פרי)", open.pick(listOf("הפרי")))
        assertEquals("מה זה תות (סדרת טלוויזיה)", open.pick(listOf("סדרת הטלוויזיה", "סדרת טלוויזיה")))
        assertEquals(null, open.pick(listOf("תות")))
    }
}
