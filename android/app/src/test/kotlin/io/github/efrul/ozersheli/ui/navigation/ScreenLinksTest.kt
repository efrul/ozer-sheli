package io.github.efrul.ozersheli.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** When a screen that is asked for from outside opens, and when an editor is asked before it. */
class ScreenLinksTest {
    private val opened = mutableListOf<Any>()
    private var asked = 0
    private var forgotten = 0
    private val links = ScreenLinks(onForgotten = { forgotten++ })

    private fun edit(entry: String) {
        links.editor = ScreenLinks.Editor(entry) { asked++ }
    }

    @Test
    fun `it waits until the editor is left`() {
        links.attach(leaves = { _, _ -> true }) { opened += it }
        edit("event")
        links.open(NotesRoute)
        assertEquals(1, asked)
        assertFalse("nothing waits to be drawn: the question is seen at once", links.arriving)
        links.moved("event")
        assertEquals("the editor is still there", emptyList<Any>(), opened)
        links.moved("calendar")
        links.moved("calendar")
        assertEquals("once", listOf<Any>(NotesRoute), opened)
        assertEquals(0, forgotten)
    }

    @Test
    fun `it is forgotten when the editor stays, and when another one comes`() {
        links.attach(leaves = { _, _ -> true }) { opened += it }
        edit("event")
        links.open(PacksRoute)
        links.open(NotesRoute)
        assertEquals(listOf(2, 1), listOf(asked, forgotten))
        links.forget()
        links.forget()
        assertEquals(2, forgotten)
        links.moved("calendar")
        assertEquals(emptyList<Any>(), opened)
    }

    @Test
    fun `a screen that does not take the place of the editor opens over it`() {
        links.attach(leaves = { entry, _ -> entry != "event" }) { opened += it }
        edit("event")
        links.open(NotesRoute)
        assertEquals(listOf<Any>(NotesRoute), opened)
        assertEquals(0, asked)
    }
}
