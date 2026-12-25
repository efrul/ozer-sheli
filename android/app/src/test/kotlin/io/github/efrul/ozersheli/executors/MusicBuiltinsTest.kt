package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.LibraryItem
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.ModeAnswer
import io.github.efrul.ozersheli.platform.MusicKind
import io.github.efrul.ozersheli.platform.MusicPlayers
import io.github.efrul.ozersheli.platform.PlayerApp
import io.github.efrul.ozersheli.platform.PlayerLink
import io.github.efrul.ozersheli.platform.PlayerNow
import io.github.efrul.ozersheli.platform.Repeat
import io.github.efrul.ozersheli.platform.Screens
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * `music.start`, `music.library` and `music.mode`: an artist, an album, a folder or a playlist by its name, and the
 * order, as the owner asked after the trial of 2026-12-25. The library is built as open players showed theirs.
 */
class MusicBuiltinsTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-25T16:00"))

    private class Song(val title: String, val artist: String, val album: String, val folder: String)

    private val songs = listOf(
        Song("בוקר", "הגפן", "החדש של הגפן", "Music"),
        Song("ערב", "הגפן", "החדש של הגפן", "Music"),
        Song("לילה", "הגפן", "הופעה חיה", "Music"),
        Song("הדקל הקטן", "הדקל", "שירי ילדים", "ילדים"),
        Song("נדנדה", "הדקל", "שירי ילדים", "ילדים"),
        Song("פרשת נח", "הרב נועם", "פרשת שבוע", "שיעורים"),
        Song("פרשת לך לך", "הרב נועם", "פרשת שבוע", "שיעורים"),
        Song("Green Leaves", "The Palms", "Green", "Music"),
    )

    /** A player that shows its library, and plays what it is told by the ways it [takes]. */
    private inner class Player(
        override val app: PlayerApp,
        private val takes: Set<String> = setOf("id", "search"),
        private val order: ModeAnswer = ModeAnswer.SET,
        /** It goes on with all its songs, whatever it was told to play. */
        private val all: Boolean = false,
        /** It takes a search, and says that it found nothing. */
        private val searchFails: Boolean = false,
        /** It takes a search, and does nothing. */
        private val ignoresSearch: Boolean = false,
        /** It did not look for its songs yet. */
        private val empty: Boolean = false,
    ) : PlayerLink {
        val told = mutableListOf<String>()
        var closed = 0
        private var now = PlayerNow()
        private var shown = emptyList<String>()

        override suspend fun items(parent: String?): List<LibraryItem> =
            of(parent).also { items -> shown = items.filter { it.plays }.map { it.title } }

        private fun of(parent: String?): List<LibraryItem> {
            fun shelf(id: String, title: String) = LibraryItem(id, title, opens = true)
            fun song(it: Song) = LibraryItem("song/" + it.title, it.title, it.artist, plays = true)
            return when {
                !app.library -> emptyList()

                parent == null -> listOf(
                    shelf("songs", "Songs"),
                    shelf("albums", "אלבומים"),
                    shelf("artists", "אמנים"),
                    shelf("more", "עוד"),
                    shelf("liked", "המועדפים"),
                )

                empty -> emptyList()

                parent == "more" -> listOf(shelf("lists", "Playlists"), shelf("folders", "תיקיות"))

                parent == "liked" -> songs.filter { it.title in setOf("נדנדה", "ערב") }.map(::song)

                parent == "lists" -> listOf(shelf("list/shabbat", "לשבת"))

                parent == "list/shabbat" -> songs.take(2).map(::song)

                parent == "artists" -> songs.distinctBy { it.artist }.map { shelf("artist/" + it.artist, it.artist) }

                parent == "albums" -> songs.distinctBy { it.album }
                    .map { LibraryItem("album/" + it.album, it.album, it.artist, opens = true) }

                parent == "folders" -> listOf(shelf("folder/Music", "Music"), shelf("folder/שיעורים", "שיעורים"))

                parent == "folder/Music" -> listOf(shelf("folder/ילדים", "ילדים")) +
                    songs.filter { it.folder == "Music" }.map(::song)

                parent == "songs" -> songs.map(::song)

                else -> {
                    val (what, name) = parent.split('/')
                    when (what) {
                        "artist" -> songs.filter { it.artist == name }.distinctBy { it.album }
                            .map { LibraryItem("album/" + it.album, it.album, it.artist, opens = true) }

                        "album" -> songs.filter { it.album == name }.map(::song)

                        else -> songs.filter { it.folder == name }.map(::song)
                    }
                }
            }
        }

        override fun now() = now

        private fun plays(song: Song, with: List<String>) {
            now = PlayerNow(true, song.title, song.artist, song.album, if (all) songs.map { it.title } else with)
        }

        override fun play(id: String) {
            told += "play $id"
            if ("id" !in takes) return
            plays(songs.first { it.title == id.removePrefix("song/") }, shown)
        }

        override fun search(name: String, by: String?, kind: MusicKind?): Boolean {
            if (searchFails || ignoresSearch) {
                told += "search $name ${kind?.id}"
                if (searchFails) now = PlayerNow(failed = true)
                return true
            }
            if ("search" !in takes) return false
            told += "search $name ${kind?.id}"
            val found = songs.filter { if (kind == MusicKind.ARTIST) it.artist == name else it.album == name }
            found.firstOrNull()?.let { first -> plays(first, found.map { it.title }) }
            return true
        }

        override fun shuffle(on: Boolean): ModeAnswer = order.also { told += "shuffle $on" }

        override fun repeat(what: Repeat): ModeAnswer = order.also { told += "repeat $what" }

        override fun close() {
            closed++
        }
    }

    private class Phone(var player: Player?, var refuses: Boolean = false) : MusicPlayers {
        var trusted = true
        var opened = Screens.Opened.NOW
        val asked = mutableListOf<String>()
        var named: String? = null

        override suspend fun choose(named: String?) = player?.app.also { this.named = named }

        override suspend fun connect(app: PlayerApp) = player.takeIf { !refuses }

        override suspend fun open(app: PlayerApp, name: String, by: String?, kind: MusicKind?): Screens.Opened {
            asked += "$name ${kind?.id}"
            return opened
        }

        override fun trusted() = trusted
    }

    private val app = PlayerApp("test.player", "Musicolet", library = true, search = true)
    private val player = Player(app)
    private val phone = Phone(player)

    private suspend fun start(name: String, kind: String? = null, order: String? = null): BuiltinResult =
        MusicStart(phone).invoke(mapOf("name" to name, "kind" to kind, "order" to order), context)

    private fun BuiltinResult.rows() = (data["items"] as List<*>).map { it as Map<*, *> }

    @Test
    fun `an album plays from its first song, and the answer names it`() = runTest {
        val album = start("הופעה חיה", "album")
        assertEquals("מנגן את האלבום הופעה חיה ב-Musicolet.", album.data["text"])
        assertEquals(true, album.data["done"])
        assertEquals(listOf("play song/לילה"), player.told)
        assertEquals("the player is let go", 1, player.closed)
    }

    @Test
    fun `an artist by the words, a folder and a playlist from the library`() = runTest {
        assertEquals("מנגן שירים של הגפן ב-Musicolet.", start("הגפן", "artist").data["text"])
        assertEquals("מנגן את התיקייה שיעורים ב-Musicolet.", start("שיעורים", "folder").data["text"])
        assertEquals(
            "a folder inside another",
            "מנגן את התיקייה ילדים ב-Musicolet.",
            start("ילדים", "folder").data["text"],
        )
        assertEquals("מנגן את הפלייליסט לשבת ב-Musicolet.", start("לשבת", "playlist").data["text"])
        assertEquals(
            "on top of the library",
            "מנגן את הפלייליסט המועדפים ב-Musicolet.",
            start("מועדפים", "playlist").data["text"],
        )
        assertEquals(
            listOf("search הגפן artist", "play song/פרשת נח", "play song/הדקל הקטן", "play song/בוקר", "play song/ערב"),
            player.told,
        )
    }

    @Test
    fun `a name as it was said, with whose it is, or in the other alphabet`() = runTest {
        assertEquals("החדש של הגפן", start("החדש של הגפן", "album").data["title"])
        assertEquals("הופעה חיה", start("הופעה חיה של הגפן", "album").data["title"])
        assertEquals("Green", start("גרין", "album").data["title"])
        assertEquals("The Palms", start("פאלמס", "artist").data["title"])
        assertEquals("שיעורים", start("השיעורים", "folder").data["title"])
    }

    @Test
    fun `the albums of an artist are a question, and one that is not there offers those that are`() = runTest {
        val which = start("הגפן", "album")
        assertEquals("איזה אלבום לנגן?", which.data["text"])
        assertEquals(listOf("החדש של הגפן", "הופעה חיה"), which.rows().map { it["name"] })
        assertEquals("לנגן את האלבום הופעה חיה", which.rows()[1]["request"])
        assertEquals("the only one of the palm", "שירי ילדים", start("הדקל", "album").data["title"])

        val none = start("הברוש", "playlist")
        assertEquals("לא מצאתי פלייליסט בשם הברוש ב-Musicolet.", none.data["text"])
        assertEquals(false, none.data["done"])
        assertEquals("לנגן אחד מהם?", none.data["ask"])
        assertEquals("לנגן את הפלייליסט לשבת", none.rows().single()["request"])
        assertEquals("nothing was opened for it", emptyList<String>(), phone.asked)
    }

    @Test
    fun `my playlist is the only one there is, and of several it asks which`() = runTest {
        assertEquals("מנגן את הפלייליסט לשבת ב-Musicolet.", start("שלי", "playlist").data["text"])
        val albums = start("שלי", "album")
        assertEquals("איזה אלבום לנגן?", albums.data["text"])
        assertEquals(5, albums.rows().size)
    }

    @Test
    fun `in random order it is anything of that name`() = runTest {
        val artist = start("הגפן", order = "shuffle")
        assertEquals("מנגן שירים של הגפן ב-Musicolet בסדר אקראי.", artist.data["text"])
        assertTrue("shuffle true" in player.told)
        assertEquals("folder", start("שיעורים", order = "shuffle").data["kind"])
        val stubborn = Phone(Player(app, order = ModeAnswer.NO))
        val text = MusicStart(stubborn).invoke(mapOf("name" to "לשבת", "order" to "shuffle"), context).data["text"]
        assertEquals("מנגן את הפלייליסט לשבת ב-Musicolet. את הסדר משנים בנגן עצמו.", text)
        val inOrder = start("הופעה חיה", "album", order = "in_order")
        assertEquals("מנגן את האלבום הופעה חיה ב-Musicolet לפי הסדר.", inOrder.data["text"])
        assertEquals("shuffle false", player.told.last())
    }

    @Test
    fun `a player that goes on with all its songs is told of as it is`() = runTest {
        phone.player = Player(app, all = true)
        assertEquals(
            "מנגן את התיקייה שיעורים ב-Musicolet. אחרי השיר הזה הנגן ממשיך ברשימה שלו.",
            start("שיעורים", "folder").data["text"],
        )
        // Of an artist nobody can tell what is theirs by the titles.
        assertEquals("מנגן שירים של הגפן ב-Musicolet.", start("הגפן", "artist").data["text"])
    }

    @Test
    fun `a name alone is left to the pack, which sends it to the player`() = runTest {
        assertEquals("ביקשתי מהנגן לנגן את ירושלים של זהב.", start("ירושלים של זהב").data["text"])
        assertEquals(emptyList<String>(), player.told)
        assertEquals(emptyList<String>(), phone.asked)
    }

    @Test
    fun `an artist whom the player cannot be asked for is one album of theirs, and the answer says which`() = runTest {
        phone.player = Player(app, takes = setOf("id"))
        assertEquals("מנגן את האלבום החדש של הגפן ב-Musicolet.", start("הגפן", "artist").data["text"])
        // A song of theirs plays already, and the player ignores the search: that is no sign that it took it.
        val deaf = Player(app, takes = setOf("id"), ignoresSearch = true)
        deaf.play("song/לילה")
        phone.player = deaf
        assertEquals("מנגן את האלבום החדש של הגפן ב-Musicolet.", start("הגפן", "artist").data["text"])
        assertEquals(listOf("play song/לילה", "search הגפן artist", "play song/בוקר"), deaf.told)
        // The player answers that it found nothing: no use in waiting for it.
        val fails = Player(app, takes = setOf("id"), searchFails = true)
        phone.player = fails
        assertEquals("מנגן את האלבום Green של The Palms ב-Musicolet.", start("The Palms", "artist").data["text"])
        assertEquals(listOf("search The Palms artist", "play song/Green Leaves"), fails.told)
    }

    @Test
    fun `a player that shows nothing or does not start is asked on its own screen`() = runTest {
        phone.refuses = true
        assertEquals("ביקשתי מ-Musicolet לנגן את האלבום הופעה חיה.", start("הופעה חיה", "album").data["text"])
        phone.refuses = false
        phone.player = Player(app, takes = emptySet())
        assertEquals("ביקשתי מ-Musicolet לנגן שירים של הגפן.", start("הגפן", "artist").data["text"])
        assertEquals(listOf("הופעה חיה album", "הגפן artist"), phone.asked)
        phone.opened = Screens.Opened.BY_TAP
        assertTrue(start("הגפן", "artist").waiting)
        phone.opened = Screens.Opened.NO
        assertFalse(start("הגפן", "artist").ok)
    }

    @Test
    fun `a player that did not look for its songs yet is asked by the words`() = runTest {
        phone.player = Player(app, empty = true)
        assertEquals("ביקשתי מ-Musicolet לנגן את האלבום הופעה חיה.", start("הופעה חיה", "album").data["text"])
        assertEquals(listOf("הופעה חיה album"), phone.asked)
    }

    @Test
    fun `a folder that cannot be asked for says so, or asks for the access it takes`() = runTest {
        phone.player = Player(app, takes = emptySet())
        phone.trusted = false
        assertEquals(AndroidNotifications.ACCESS, MissingAccess.permission(start("שיעורים", "folder").error))
        phone.player = Player(app.copy(library = false))
        val none = start("שיעורים", "folder")
        assertTrue(none.ok)
        assertEquals("Musicolet לא מראה לעוזר את התיקיות שלו, ולכן אי אפשר לבקש ממנו תיקייה.", none.data["text"])
        phone.player = null
        assertFalse(start("שיעורים", "folder").ok)
    }

    @Test
    fun `an automation is checked without playing`() = runTest {
        val dry = MusicStart(phone).invoke(mapOf("name" to "הגפן", "kind" to "artist"), context.copy(dryRun = true))
        assertTrue(dry.ok)
        assertEquals(emptyList<String>(), player.told)
        assertTrue(MusicMode(phone).invoke(mapOf("mode" to "shuffle"), context.copy(dryRun = true)).ok)
        assertEquals(emptyList<String>(), player.told)
    }

    @Test
    fun `what there is to choose from`() = runTest {
        suspend fun list(kind: String, by: String? = null) =
            MusicLibrary(phone).invoke(mapOf("kind" to kind, "by" to by), context)
        val albums = list("album")
        assertEquals("יש 5 אלבומים ב-Musicolet: החדש של הגפן, הופעה חיה, שירי ילדים ועוד 2.", albums.data["text"])
        assertEquals("לנגן אחד מהם?", albums.data["ask"])
        assertEquals("הגפן", albums.rows().first()["detail"])
        assertEquals("יש 2 אלבומים של הגפן ב-Musicolet: החדש של הגפן והופעה חיה.", list("album", "הגפן").data["text"])
        assertEquals("יש פלייליסט אחד ב-Musicolet: לשבת.", list("playlist").data["text"])
        assertEquals("לנגן את הפלייליסט לשבת?", list("playlist").data["ask"])
        assertEquals("לנגן אחת מהן?", list("folder").data["ask"])
        assertEquals("אין אלבומים של הברוש ב-Musicolet.", list("album", "הברוש").data["text"])
        assertNull(list("album", "הברוש").data["ask"])
        phone.refuses = true
        assertEquals("Musicolet לא מראה לעוזר את האלבומים שלו.", list("album").data["text"])
    }

    @Test
    fun `the order and the repeating`() = runTest {
        suspend fun mode(mode: String, on: String = "on") =
            MusicMode(phone).invoke(mapOf("mode" to mode, "on" to on), context)
        assertEquals("סדר אקראי הופעל ב-Musicolet.", mode("shuffle").data["text"])
        assertEquals("סדר אקראי כבוי ב-Musicolet.", mode("shuffle", "off").data["text"])
        assertEquals("מכאן לפי הסדר ב-Musicolet.", mode("in_order").data["text"])
        assertEquals("השיר הזה יחזור על עצמו ב-Musicolet.", mode("repeat_one").data["text"])
        assertEquals("הרשימה תחזור על עצמה ב-Musicolet.", mode("repeat_all").data["text"])
        assertEquals("החזרה כבויה ב-Musicolet.", mode("repeat_all", "off").data["text"])
        assertEquals(
            listOf("shuffle true", "shuffle false", "shuffle false", "repeat ONE", "repeat ALL", "repeat NONE"),
            player.told,
        )
        phone.player = Player(app, order = ModeAnswer.PRESSED)
        assertEquals("לחצתי על הכפתור ב-Musicolet. אפשר לבקש שוב כדי להחליף.", mode("shuffle").data["text"])
        phone.player = Player(app, order = ModeAnswer.NO)
        assertEquals("Musicolet לא נותן לעוזר לשנות את זה.", mode("shuffle").data["text"])
        assertEquals(false, mode("shuffle").data["done"])
        phone.refuses = true
        assertFalse(mode("shuffle").ok)
        phone.trusted = false
        assertEquals(AndroidNotifications.ACCESS, MissingAccess.permission(mode("shuffle").error))
    }
}
