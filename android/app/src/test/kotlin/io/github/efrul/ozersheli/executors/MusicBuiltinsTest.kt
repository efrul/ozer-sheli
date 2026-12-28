package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.LibraryItem
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.ModeAnswer
import io.github.efrul.ozersheli.platform.MusicKind
import io.github.efrul.ozersheli.platform.MusicPlayers
import io.github.efrul.ozersheli.platform.MusicShelves
import io.github.efrul.ozersheli.platform.PhoneSongs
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
        /** Its folders begin from the storage, each with a row that plays all that is in it. */
        private val storage: Boolean = false,
        /** It shows nothing of its own, and is given the music files of the phone. */
        private val files: Map<LibraryItem, List<Song>>? = null,
        override val tells: Boolean = true,
    ) : PlayerLink {
        override val nested = files == null
        val told = mutableListOf<String>()
        var closed = 0
        private var now = PlayerNow()
        private var shown = emptyList<String>()

        override suspend fun items(parent: String?): List<LibraryItem> =
            of(parent).also { items -> shown = items.filter { it.id.startsWith("song/") }.map { it.title } }

        private fun of(parent: String?): List<LibraryItem> {
            fun shelf(id: String, title: String) = LibraryItem(id, title, opens = true)
            fun song(it: Song) = LibraryItem("song/" + it.title, it.title, it.artist, plays = true)
            fun all(id: String, title: String) = LibraryItem("all/$id", "נגן: $title", "תיקיות", plays = true)
            return when {
                files != null -> when (parent) {
                    null -> listOf(shelf("artist", "אמנים"), shelf("album", "אלבומים"), shelf("folder", "תיקיות"))
                    "artist", "album", "folder" -> files.keys.filter { it.id.startsWith("$parent/") }
                    else -> files.entries.first { it.key.id == parent }.value.map(::song)
                }

                !app.library -> emptyList()

                storage && parent == "folders" -> listOf(all("", "Storage"), shelf("at/phone", "אחסון פנימי"))

                storage && parent == "at/phone" -> listOf(all("phone", "אחסון פנימי"), shelf("at/Music", "Music"))

                storage && parent == "at/Music" ->
                    listOf(all("Music", "Music"), shelf("at/ילדים", "ילדים"), shelf("at/שיעורים", "שיעורים"))

                storage && parent?.startsWith("at/") == true -> {
                    val name = parent.removePrefix("at/")
                    listOf(all(name, name)) + songs.filter { it.folder == name }.map(::song)
                }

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
            files?.entries?.first { it.key.id == id }?.value?.let { given ->
                if (tells) plays(given.first(), given.map { it.title })
                return
            }
            val folder = id.removePrefix("all/").takeIf { it != id }
            if (folder == null) return plays(songs.first { it.title == id.removePrefix("song/") }, shown)
            val inside = songs.filter { it.folder == folder || folder == "Music" }
            plays(inside.last(), inside.map { it.title })
        }

        override fun search(name: String, by: String?, kind: MusicKind?): Boolean {
            if (searchFails || ignoresSearch) {
                told += "search $name ${kind?.id}"
                if (searchFails) now = PlayerNow(failed = true)
                return true
            }
            if ("search" !in takes) return false
            told += listOfNotNull("search $name ${kind?.id}", by).joinToString(" of ")
            val found = songs.filter { song ->
                val named = if (kind == MusicKind.ARTIST) song.artist == name else name in listOf(song.album, "אימון")
                named && (by == null || song.artist == by)
            }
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
        var others = emptyList<Player>()
        var trusted = true
        var missing: String? = null
        var opened = Screens.Opened.NOW
        val asked = mutableListOf<String>()
        var named: String? = null

        override suspend fun choose(named: String?) = player?.app.also { this.named = named }

        override suspend fun others(than: PlayerApp) = others.map { it.app }

        override suspend fun connect(app: PlayerApp) =
            others.firstOrNull { it.app == app } ?: player.takeIf { !refuses }

        override suspend fun open(app: PlayerApp, name: String, by: String?, kind: MusicKind?): Screens.Opened {
            asked += "$name ${kind?.id}"
            if (startsOnScreen) {
                refuses = false
                player?.search(name, by, kind)
            }
            return opened
        }

        /** The player that was not running does, once its screen was opened. */
        var startsOnScreen = false

        override fun trusted() = trusted

        override fun missing(app: PlayerApp) = missing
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
        assertEquals("מנגן את האלבום הופעה חיה ב-Musicolet.", start("הופעה חיה", "album").data["text"])
        assertEquals("nothing was opened for it", emptyList<String>(), phone.asked)
        phone.player = Player(app, empty = true, takes = setOf("id"))
        assertEquals("ביקשתי מ-Musicolet לנגן את האלבום הופעה חיה.", start("הופעה חיה", "album").data["text"])
        assertEquals("it takes no words but on its screen", listOf("הופעה חיה album"), phone.asked)
    }

    /** As Samsung Music, which the owner uses: it refuses to show its library, and takes a request by words. */
    private val closed = PlayerApp("test.closed", "Samsung Music", library = false, search = true)

    @Test
    fun `a player that hides its library is asked by the words, and it is heard what it plays`() = runTest {
        val player = Player(closed)
        phone.player = player
        assertEquals("מנגן את האלבום הופעה חיה ב-Samsung Music.", start("הופעה חיה", "album").data["text"])
        assertEquals("מנגן שירים של הגפן ב-Samsung Music.", start("הגפן", "artist").data["text"])
        assertEquals(
            "מנגן את האלבום הופעה חיה של הגפן ב-Samsung Music בסדר אקראי.",
            start("הופעה חיה של הגפן", "album", order = "shuffle").data["text"],
        )
        assertEquals(
            listOf("search הופעה חיה album", "search הגפן artist", "search הופעה חיה album of הגפן", "shuffle true"),
            player.told,
        )
        // It plays on as before when it knows no such name, and nobody can tell of a list which one plays.
        val none = start("הברוש", "album")
        assertEquals("Samsung Music לא התחיל לנגן את האלבום הברוש. אולי אין בו אלבום בשם הזה.", none.data["text"])
        assertEquals(false, none.data["done"])
        assertEquals("ביקשתי מ-Samsung Music לנגן את הפלייליסט אימון.", start("אימון", "playlist").data["text"])
        assertEquals(emptyList<String>(), phone.asked)
        // It obeys only an app with notification access, so without it the request goes by the screen.
        phone.trusted = false
        assertEquals("ביקשתי מ-Samsung Music לנגן את האלבום הופעה חיה.", start("הופעה חיה", "album").data["text"])
        assertEquals(listOf("הופעה חיה album"), phone.asked)
    }

    @Test
    fun `the order is set also after the player opened on its own screen, or the answer says that it is not`() =
        runTest {
            val player = Player(closed)
            phone.player = player
            phone.refuses = true
            phone.startsOnScreen = true
            val shuffled = start("הופעה חיה", "album", order = "shuffle")
            assertEquals("ביקשתי מ-Samsung Music לנגן את האלבום הופעה חיה בסדר אקראי.", shuffled.data["text"])
            assertEquals("shuffle true", player.told.last())
            phone.refuses = true
            phone.startsOnScreen = false
            assertEquals(
                "ביקשתי מ-Samsung Music לנגן את האלבום הופעה חיה. את הסדר משנים בנגן עצמו.",
                start("הופעה חיה", "album", order = "shuffle").data["text"],
            )
        }

    @Test
    fun `a folder is played by another player when the chosen one does not show its folders`() = runTest {
        phone.player = Player(closed)
        phone.others = listOf(Player(app.copy(packageName = "test.empty", label = "Empty"), empty = true), player)
        assertEquals(
            "מנגן את התיקייה שיעורים ב-Musicolet. Samsung Music לא מראה לעוזר את התיקיות שלו.",
            start("שיעורים", "folder").data["text"],
        )
        val none = start("הברוש", "folder")
        assertEquals(
            "לא מצאתי תיקייה בשם הברוש ב-Musicolet. Samsung Music לא מראה לעוזר את התיקיות שלו.",
            none.data["text"],
        )
        assertEquals(listOf("Music", "שיעורים"), none.rows().map { it["name"] })
        val albums = MusicLibrary(phone).invoke(mapOf("kind" to "album"), context)
        assertEquals(
            "יש 5 אלבומים ב-Musicolet: החדש של הגפן, הופעה חיה, שירי ילדים ועוד 2. " +
                "Samsung Music לא מראה לעוזר את האלבומים שלו.",
            albums.data["text"],
        )
    }

    /** What the music files of the phone are of, as Android's database gives them ([PhoneSongs]). */
    private val files = mapOf(
        of("artist", "הגפן") to songs.filter { it.artist == "הגפן" },
        of("artist", "The Palms") to songs.filter { it.artist == "The Palms" },
        of("album", "הופעה חיה", "הגפן") to songs.filter { it.album == "הופעה חיה" },
        of("folder", "נח", "שיעורים") to songs.filter { it.folder == "שיעורים" },
        of("folder", "שיעורים", "Music") to songs.filter { it.folder == "שיעורים" },
        of("folder", "שיעורים", "ישן") to songs.takeLast(1),
    )

    private fun of(kind: String, name: String, inside: String? = null) =
        LibraryItem("$kind/$inside/$name", name, inside, plays = true, opens = true)

    @Test
    fun `a player that takes songs is given those of the folder, the album or the artist`() = runTest {
        val player = Player(closed.copy(takesSongs = true), files = files)
        phone.player = player
        assertEquals("מנגן את האלבום הופעה חיה ב-Samsung Music.", start("הופעה חיה", "album").data["text"])
        assertEquals("מנגן שירים של The Palms ב-Samsung Music.", start("פאלמס", "artist").data["text"])
        assertEquals("מנגן את התיקייה נח ב-Samsung Music.", start("נח", "folder").data["text"])
        assertEquals(
            listOf("play album/הגפן/הופעה חיה", "play artist/null/The Palms", "play folder/שיעורים/נח"),
            player.told,
        )
        // Two folders of one name: which, and each is asked for by the folder that it is in.
        val which = start("שיעורים", "folder")
        assertEquals("איזו תיקייה לנגן?", which.data["text"])
        assertEquals(listOf("Music", "ישן"), which.rows().map { it["detail"] })
        assertEquals("לנגן את התיקייה שיעורים של ישן", which.rows()[1]["request"])
        assertEquals("מנגן את התיקייה שיעורים ב-Samsung Music.", start("שיעורים של ישן", "folder").data["text"])
        assertEquals("play folder/ישן/שיעורים", player.told.last())
        assertEquals("nothing was opened for it", emptyList<String>(), phone.asked)
        val all = MusicLibrary(phone).invoke(mapOf("kind" to "folder"), context)
        assertEquals("יש 3 תיקיות ב-Samsung Music: נח, שיעורים ושיעורים.", all.data["text"])
    }

    @Test
    fun `a player that nobody hears is only asked, and once`() = runTest {
        val player = Player(closed.copy(takesSongs = true), files = files, tells = false)
        phone.player = player
        phone.trusted = false
        assertEquals("ביקשתי מ-Samsung Music לנגן את התיקייה נח.", start("נח", "folder").data["text"])
        assertEquals(1, player.told.size)
        assertEquals(
            "ביקשתי מ-Samsung Music לנגן את התיקייה נח. את הסדר משנים בנגן עצמו.",
            start("נח", "folder", order = "shuffle").data["text"],
        )
    }

    @Test
    fun `a folder of a player that takes songs asks for the music files, and an album does without them`() = runTest {
        phone.player = Player(closed.copy(takesSongs = true))
        phone.others = listOf(player)
        phone.missing = PhoneSongs.ACCESS
        assertEquals(PhoneSongs.ACCESS, MissingAccess.permission(start("שיעורים", "folder").error))
        assertEquals("not by another player before that", emptyList<String>(), player.told)
        val list = MusicLibrary(phone).invoke(mapOf("kind" to "album"), context)
        assertEquals(PhoneSongs.ACCESS, MissingAccess.permission(list.error))
        assertEquals("מנגן את האלבום הופעה חיה ב-Samsung Music.", start("הופעה חיה", "album").data["text"])
    }

    @Test
    fun `a folder deep inside the storage is found, and plays by the row that plays all of it`() = runTest {
        val player = Player(app, storage = true)
        phone.player = player
        assertEquals("מנגן את התיקייה שיעורים ב-Musicolet.", start("שיעורים", "folder").data["text"])
        assertEquals("play all/שיעורים", player.told.last())
        // What plays first is in a folder inside it, and is not among its own songs.
        assertEquals("מנגן את התיקייה Music ב-Musicolet.", start("Music", "folder").data["text"])
        assertEquals("play all/Music", player.told.last())
        // In random order it begins with any song of it.
        assertEquals("מנגן את התיקייה ילדים ב-Musicolet בסדר אקראי.", start("ילדים", "folder", "shuffle").data["text"])
        assertTrue(player.told.toString(), player.told[2].startsWith("play song/"))
        val folders = MusicLibrary(phone).invoke(mapOf("kind" to "folder"), context)
        assertEquals("יש 2 תיקיות ב-Musicolet: ילדים ושיעורים.", folders.data["text"])
    }

    @Test
    fun `of many names only those near the one that was said are offered`() = runTest {
        val many = List(30) { LibraryItem("album/$it", "אוסף $it", opens = true) } +
            LibraryItem("album/a", "ההופעה הגדולה בפארק", opens = true) +
            LibraryItem("album/b", "<unknown>", opens = true)
        val shelves = MusicShelves(player)
        assertEquals(listOf("ההופעה הגדולה בפארק"), shelves.near("ההופעה הקטנה", many).map { it.title })
        assertEquals(emptyList<LibraryItem>(), shelves.near("הברוש", many))
        assertEquals("the few there are", 3, shelves.near("הברוש", many.take(3)).size)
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

    /** What a name is found to be: a kind, "search", or "asks". */
    private suspend fun find(
        name: String,
        said: String? = null,
        usual: String? = null,
        order: String? = null,
        mayAsk: Boolean = true,
        on: Phone = phone,
    ): String {
        val args = mapOf("name" to name, "kind" to (said ?: usual), "order" to order)
        val kept = if (usual == null) emptySet() else setOf("kind")
        val found = MusicFind(on).invoke(args, context.copy(kept = kept, mayAsk = mayAsk))
        return when {
            found.asks != null -> "asks ${found.asks}"
            found.data["search"] == true -> "search"
            else -> found.data["kind"]?.toString() ?: "any"
        }
    }

    @Test
    fun `a name alone is what the player has by it`() = runTest {
        assertEquals("artist", find("הגפן"))
        assertEquals("only an artist, whatever is usual", "artist", find("הגפן", usual = "album"))
        assertEquals("album", find("הופעה חיה", usual = "artist"))
        assertEquals("folder", find("שיעורים"))
        assertEquals("song", find("נדנדה", usual = "folder"))
        assertEquals("playlist", find("לשבת"))
        assertEquals("nothing was started", emptyList<String>(), player.told)
        assertEquals("the player is let go each time", 6, player.closed)
    }

    @Test
    fun `a name of several things, or of none, is what is usual, or else it is asked`() = runTest {
        // It is a folder inside another, and only near the album "שירי ילדים".
        assertEquals("folder", find("ילדים", usual = "album"))
        // An artist and an album of one name.
        val both = Phone(
            Player(
                app,
                files = mapOf("artist/a" to "הגפן", "album/a" to "הגפן").map { (id, name) ->
                    LibraryItem(id, name, plays = true, opens = true) to songs.take(2)
                }.toMap(),
            ),
        )
        assertEquals("asks kind", find("הגפן", on = both))
        assertEquals("album", find("הגפן", usual = "album", on = both))
        assertEquals("artist", find("הגפן", usual = "song", on = both))
        assertEquals("asks kind", find("ירושלים של זהב"))
        assertEquals("song", find("ירושלים של זהב", usual = "song"))
        assertEquals("search", find("ירושלים של זהב", mayAsk = false))
        val refuses = Phone(player, refuses = true)
        assertEquals("asks kind", find("הגפן", on = refuses))
        assertEquals("artist", find("הגפן", usual = "artist", on = refuses))
        assertEquals("no player to ask", "search", find("הגפן", on = Phone(null)))
        assertEquals("many songs in random order", "any", find("הגפן", usual = "song", order = "shuffle"))
    }

    @Test
    fun `a song or songs of someone are their songs, and what was said stays`() = runTest {
        assertEquals("artist", find("הגפן", said = "song"))
        assertEquals("song", find("נדנדה", said = "song"))
        assertEquals("song", find("ערב של הגפן", said = "song"))
        assertEquals("song", find("ירושלים של זהב", said = "song"))
        assertEquals("artist", find("הברוש", said = "artist"))
        assertEquals("album", find("הגפן", said = "album"))
        assertEquals("folder", find("הגפן", said = "folder"))
    }

    @Test
    fun `a song by its name plays from the library`() = runTest {
        assertEquals("מנגן את השיר נדנדה ב-Musicolet.", start("נדנדה", "song").data["text"])
        assertEquals("play song/נדנדה", player.told.single())
    }

    @Test
    fun `whether there is one of that name`() = runTest {
        suspend fun has(kind: String, name: String) =
            MusicLibrary(phone).invoke(mapOf("kind" to kind, "name" to name), context)
        val lessons = has("folder", "שיעורים")
        assertEquals("כן, יש ב-Musicolet תיקייה בשם שיעורים.", lessons.data["text"])
        assertEquals("לנגן את התיקייה שיעורים?", lessons.data["ask"])
        assertEquals(listOf("לנגן את התיקייה שיעורים"), lessons.rows().map { it["request"] })
        assertEquals("יש 2 אלבומים כאלה ב-Musicolet: החדש של הגפן והופעה חיה.", has("album", "הגפן").data["text"])
        assertEquals("לא מצאתי תיקייה בשם הברוש ב-Musicolet.", has("folder", "הברוש").data["text"])
        phone.refuses = true
        assertEquals("Musicolet לא מראה לעוזר את התיקיות שלו.", has("folder", "שיעורים").data["text"])
        phone.missing = "android.permission.READ_MEDIA_AUDIO"
        assertEquals(MusicLines.NO_FILES, has("folder", "שיעורים").error)
    }

    @Test
    fun `what there is to choose from`() = runTest {
        suspend fun list(kind: String, by: String? = null) =
            MusicLibrary(phone).invoke(mapOf("kind" to kind, "by" to by), context)
        val albums = list("album")
        assertEquals("יש 5 אלבומים ב-Musicolet: החדש של הגפן, הופעה חיה, שירי ילדים ועוד 2.", albums.data["text"])
        assertEquals("לנגן אחד מהם?", albums.data["ask"])
        assertEquals("הגפן", albums.rows().first()["detail"])
        assertEquals(
            "not \"1\" and \"?\" first",
            listOf(0, 1, 2, 2),
            listOf("ערב", "Green", "?ערב", "1").map(MusicLines::rank),
        )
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
        assertEquals("Musicolet לא מנגן עכשיו. אחרי שמתחילים לנגן בו אפשר לבקש שוב.", mode("shuffle").data["text"])
        assertEquals(false, mode("shuffle").data["done"])
        phone.trusted = false
        assertEquals(AndroidNotifications.ACCESS, MissingAccess.permission(mode("shuffle").error))
    }
}
