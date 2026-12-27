package io.github.efrul.ozersheli.nlu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Where to go and nothing else ([Known.ADDRESSES], docs/nlu/stage1-rules.md §2.4). */
class AddressesTest {
    private val recognizer = RuleRecognizer(
        listOf(
            IntentSpec(
                toolId = "test.show",
                sentences = listOf("{to}", "~show את {to}"),
                slots = mapOf("to" to SlotSpec(SlotType.PLACE, required = true, known = Known.ADDRESSES)),
            ),
            IntentSpec(
                toolId = "test.trip",
                sentences = listOf("ל{to}", "מ{from} ל{to}"),
                slots = mapOf(
                    "from" to SlotSpec(SlotType.PLACE, known = Known.ADDRESSES),
                    "to" to SlotSpec(SlotType.PLACE, required = true, known = Known.ADDRESSES),
                ),
            ),
        ),
        Fixtures.global,
    )

    private fun read(text: String) = recognizer.recognize(text, Fixtures.context).firstOrNull { it.isAddress }

    private fun place(text: String) = (read(text)?.params?.get("to") as? SlotValue.Entity)?.query

    @Test
    fun `a town, a street with a house and a site are where to go`() {
        val said = mapOf(
            "חיפה" to "חיפה",
            "באר שבע" to "באר שבע",
            "הכותל" to "הכותל",
            "הרצל 14" to "הרצל 14",
            "הרצל ארבע עשרה בחולון" to "הרצל 14 בחולון",
            "רחוב הדקל 5" to "רחוב הדקל 5",
            "קניון עזריאלי" to "קניון עזריאלי",
            "לחיפה" to "חיפה",
            "לרחוב הדקל 5 בחולון" to "רחוב הדקל 5 בחולון",
            "מחיפה לתל אביב" to "תל אביב",
        )
        assertEquals(said, said.mapValues { (text, _) -> place(text) })
    }

    @Test
    fun `other words alone are not`() {
        val none =
            listOf("קו 14", "פרק 14", "לסבתא", "לשבת", "ניווט לבאר שבע", "באוטובוס הרצל 14", "מאמא לסבתא", "הרצל")
        assertEquals(emptyList<String>(), none.filter { read(it) != null })
    }

    @Test
    fun `a sentence with words of its own takes any place, and is above an address alone`() {
        val named = recognizer.recognize("תראה את המסעדה של דני", Fixtures.context).first()
        assertEquals("test.show", named.toolId)
        assertTrue(!named.isAddress)
        assertTrue(read("חיפה")!!.score in NluConfig().executeThreshold..0.9)
    }
}
