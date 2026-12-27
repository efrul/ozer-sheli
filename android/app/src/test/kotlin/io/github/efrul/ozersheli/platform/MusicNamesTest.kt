package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.nlu.InstalledApps
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    private fun MusicNames.has(name: String): Boolean = InstalledApps(shown.value).distance(name.split(' ')) != null

    private suspend fun names(songs: Songs) = MusicNames(folder.root.resolve("artists"), songs).also { it.all() }

    @Test
    fun `the artists of the files once they may be read, and each of those who play together`() = runTest {
        assertNull("nothing is known", names(Songs(may = false, "הגפן")).all())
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
