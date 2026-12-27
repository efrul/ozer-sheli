package io.github.efrul.ozersheli.platform

/** What can be asked of a player by its name. The ids are those of the lists of the pack `core.music`. */
enum class MusicKind(
    val id: String,
    /** "אלבום"; with ה, the one that was named. */
    val one: String,
    val many: String,
    /** "אחד מהם", or "אחת מהן". */
    val oneOfThem: String,
    /** How players call the shelf of these in their library: in Hebrew or English, by the language of the phone. */
    private val shelf: Regex,
) {
    ARTIST("artist", "אמן", "אמנים", "אחד מהם", Regex("artist|performer|אמני|זמרי|מבצע")),
    ALBUM("album", "אלבום", "אלבומים", "אחד מהם", Regex("album|אלבומ|דיסק")),
    PLAYLIST("playlist", "פלייליסט", "פלייליסטים", "אחד מהם", Regex("play ?list|פלייליסט|רשימות|רשימת")),
    FOLDER("folder", "תיקייה", "תיקיות", "אחת מהן", Regex("folder|director|תיקי")),
    SONG("song", "שיר", "שירים", "אחד מהם", Regex("song|track|שירים|רצועות")),
    ;

    /** Whether [item] is the shelf of these, by its title or by its id ("__BY_ALBUM__"). */
    fun isShelf(item: LibraryItem): Boolean = item.opens &&
        (shelf.containsMatchIn(item.title.lowercase()) || shelf.containsMatchIn(item.id.lowercase()))

    /** The request that plays [name], one of these: "לנגן את האלבום הופעה חיה", "לנגן שירים של הגפן". */
    fun request(name: String, by: String? = null): String {
        val whose = if (by == null) "" else " של $by"
        return if (this == ARTIST) "לנגן שירים של $name" else "לנגן את ה$one $name$whose"
    }

    companion object {
        private const val WHOSE = " של "

        fun of(id: String?): MusicKind? = entries.firstOrNull { it.id == id }

        /** "הופעה חיה של הגפן" as a name and whose it is, at each "של" that is in it. */
        fun whose(name: String): List<Pair<String, String>> {
            val parts = name.split(WHOSE)
            return (parts.size - 1 downTo 1).map { i ->
                parts.take(i).joinToString(WHOSE) to parts.drop(i).joinToString(WHOSE)
            }
        }
    }
}

/** A player on the phone. */
data class PlayerApp(
    val packageName: String,
    val label: String,
    /** It shows its library to other apps, as to a car (`MediaBrowserService`). */
    val library: Boolean,
    /** It takes a request by name (`MEDIA_PLAY_FROM_SEARCH`). */
    val search: Boolean,
    /** It plays a list of the music files on the phone that another app gives it. */
    val takesSongs: Boolean = false,
)

/** Something in the library of a player: a song that plays, or a shelf, an album or a folder that opens. */
data class LibraryItem(
    val id: String,
    val title: String,
    /** Usually whose it is. */
    val detail: String? = null,
    val plays: Boolean = false,
    val opens: Boolean = false,
) {
    /** Whether this is the row that plays all of [folder], as some players put on top of what is in it. */
    fun isAllOf(folder: LibraryItem): Boolean =
        plays && !opens && title.endsWith(folder.title) && ALL.containsMatchIn(title.lowercase())

    private companion object {
        /** "נגן: שיעורים", "Play: Lessons". */
        val ALL = Regex("^(play|נגן|ניגון|הפעל)[ :]")
    }
}

/** What a player says of itself now. */
data class PlayerNow(
    val playing: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    /** The titles of what is to play, when the player tells. */
    val queue: List<String>? = null,
    /** The player says that something went wrong, such as a search that found nothing. */
    val failed: Boolean = false,
    /** How far into it the player is, in milliseconds. */
    val position: Long = 0,
) {
    /** Whether the player took up something since [before]: another song or list, or the same song from its start. */
    fun isNewSince(before: PlayerNow): Boolean = !before.playing || title != before.title || artist != before.artist ||
        album != before.album || queue != before.queue || position < before.position
}

/** Which part of what plays starts again at its end. */
enum class Repeat { NONE, ONE, ALL }

/** What became of a request to change the order or the repeating. */
enum class ModeAnswer {
    /** The player took it. */
    SET,

    /** The player has only a button of its own for it, and that was pressed: nobody knows which way it went. */
    PRESSED,

    /** The player has no way for it. */
    NO,

    /** The player does not run now, and takes it only once it plays. */
    AWAY,
}

/** A connection to a player: what is in its library, and what it is told. */
interface PlayerLink {
    val app: PlayerApp

    /** Whether the player says what it plays: to an app that it shows its library, or that has notification access. */
    val tells: Boolean

    /** Whether folders are to be looked for inside others, or all of them are on their shelf. */
    val nested: Boolean

    /** What is in [parent] of the library, or on top of it; empty when the player shows none. */
    suspend fun items(parent: String? = null): List<LibraryItem>

    fun now(): PlayerNow

    /** Plays the item [id] of the library. */
    fun play(id: String)

    /** Asks for [name] of [kind], and whose it is ([by]), in words; false when the player takes no such request. */
    fun search(name: String, by: String?, kind: MusicKind?): Boolean

    fun shuffle(on: Boolean): ModeAnswer

    fun repeat(what: Repeat): ModeAnswer

    fun close()
}

/** The players of the phone, or a fake in tests. */
interface MusicPlayers {
    /** The player to ask: the one [named] by its package, or else the one that plays, the phone's default, or any. */
    suspend fun choose(named: String?): PlayerApp?

    /** The players besides [than] that may show their library, for what [than] does not show. */
    suspend fun others(than: PlayerApp): List<PlayerApp>

    /** Connects to [app] without opening its screen; null when it does not let the assistant. */
    suspend fun connect(app: PlayerApp): PlayerLink?

    /** Opens the screen of [app] with a request for [name]. */
    suspend fun open(app: PlayerApp, name: String, by: String?, kind: MusicKind?): Screens.Opened

    /** Whether the assistant has notification access. Without it, many players take no commands from it. */
    fun trusted(): Boolean

    /** The permission that the assistant needs to give [app] the songs themselves, as long as it does not have it. */
    fun missing(app: PlayerApp): String?
}
