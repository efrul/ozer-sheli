package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.nlu.Known
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KnownNamesIndexTest {
    private fun KnownNamesIndex.knows(kind: String, vararg words: String): Boolean? =
        known()[kind]?.let { it.distance(words.toList()) != null }

    @Test
    fun `what the app keeps is known as it changes`() = runTest {
        val lists = MutableStateFlow(listOf("קניות"))
        val names = KnownNamesIndex(mapOf(Known.LISTS to lists), emptyMap(), backgroundScope) { 0L }
        runCurrent()
        assertEquals(true, names.knows(Known.LISTS, "קניות"))
        assertEquals(false, names.knows(Known.LISTS, "ספרים"))
        lists.value += " ספרים "
        runCurrent()
        assertEquals(true, names.knows(Known.LISTS, "ספרים"))
    }

    @Test
    fun `what the phone keeps is read again after a few minutes`() = runTest {
        var now = 0L
        var reads = 0
        var contacts: List<String>? = emptyList()
        val names = KnownNamesIndex(
            emptyMap(),
            mapOf(Known.CONTACTS to { contacts.also { reads++ } }, Known.ARTISTS to { error("no music") }),
            backgroundScope,
        ) { now }
        runCurrent()
        assertEquals(false, names.knows(Known.CONTACTS, "רונית"))
        contacts = listOf("רונית לב", "רונית")
        names.known()
        runCurrent()
        assertEquals("and not for the artists, which it may not see", 1, reads)
        now += 5 * 60_000
        names.known()
        runCurrent()
        assertEquals(2, reads)
        assertEquals(true, names.knows(Known.CONTACTS, "רונית"))
        assertNull(names.known()[Known.ARTISTS])
    }

    @Test
    fun `without access nothing is known, and access that was just given counts from the next request`() = runTest {
        var contacts: List<String>? = null
        val names = KnownNamesIndex(emptyMap(), mapOf(Known.CONTACTS to { contacts }), backgroundScope) { 0L }
        runCurrent()
        assertNull(names.knows(Known.CONTACTS, "רונית"))
        runCurrent()
        contacts = listOf("רונית לב", "רונית")
        names.known()
        runCurrent()
        assertEquals(true, names.knows(Known.CONTACTS, "רונית"))
    }
}
