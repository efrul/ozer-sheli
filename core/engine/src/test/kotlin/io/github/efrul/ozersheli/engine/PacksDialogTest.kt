package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.Known
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/** Short conversations with the project's packs: what is missing is asked, and the answer is read with what it answers. */
class PacksDialogTest {
    private val packs = PacksFixture(
        "core.navigation",
        "core.calls",
        "core.messages",
        "core.apps",
        "core.assistant",
        "core.notes",
        known = mapOf(Known.CONTACTS to listOf("רונית", "רונית לב")),
    )

    private suspend fun asks(text: String, question: String) =
        assertEquals(question, assertInstanceOf(Response.NeedsInput::class.java, packs.say(text)).question, text)

    @Test
    fun `a verb alone asks what is missing`() = runTest {
        asks("תפתחו", "איזו אפליקציה לפתוח?")
        packs.say("את הפתקים")
        assertEquals("screens.open", packs.tool)
        asks("להתקשר", "למי להתקשר?")
        packs.say("לרונית")
        assertEquals("phone.call", packs.tool)
    }

    @Test
    fun `the name of a tool asks what is missing, and the answer is read as after its verb`() = runTest {
        asks("ניווט ליעד", "לאן לנווט?")
        packs.say("לרמת גן")
        assertEquals("ניווט ליעד: רמת גן", packs.read)
        asks("ניווט ליעד", "לאן לנווט?")
        packs.say("הביתה")
        assertEquals("navigate.home", packs.tool)
    }

    @Test
    fun `a known contact is not cut in the middle`() = runTest {
        asks("תשלח", "למי לשלוח?")
        asks("לרונית לב", "מה לכתוב?")
        packs.say("בטל")
        asks("תשלח הודעה לרונית לב", "מה לכתוב?")
    }
}
