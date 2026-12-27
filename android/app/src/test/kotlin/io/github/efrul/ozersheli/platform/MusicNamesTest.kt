package io.github.efrul.ozersheli.platform

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class MusicNamesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class Songs(var may: Boolean, vararg artists: String) : PhoneSongs {
        private val artists = artists.map { LibraryItem("artist/$it", it) }

        override fun allowed() = may

        override suspend fun items(parent: String?) = if (parent == "artist") artists else emptyList()
    }

    private fun MusicNames.has(name: String): Boolean = known()?.distance(name.split(' ')) != null

    private suspend fun TestScope.names(songs: Songs): MusicNames {
        val names = MusicNames(folder.root.resolve("artists"), songs, backgroundScope)
        // Reading the file is on a thread of its own.
        repeat(100) {
            testScheduler.runCurrent()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(2) }
        }
        return names
    }

    @Test
    fun `the artists of the files once they may be read, and each of those who play together`() = runTest {
        assertNull("nothing is known", names(Songs(may = false, "הגפן")).known())
        val names = names(Songs(may = true, "הגפן, נגה ברק", "1", "?"))
        assertEquals(listOf(true, true, false), listOf("הגפן", "נגה ברק", "1").map { names.has(it) })
    }

    @Test
    fun `those that a player showed are known the next time too`() = runTest {
        names(Songs(may = false)).saw(listOf("הדקל", "The Palms"))
        val later = names(Songs(may = false))
        assertEquals(listOf(true, true, false), listOf("הדקל", "the palms", "הגפן").map { later.has(it) })
        later.saw(emptyList())
        assertEquals("a player that shows nothing takes none away", true, later.has("הדקל"))
    }
}
