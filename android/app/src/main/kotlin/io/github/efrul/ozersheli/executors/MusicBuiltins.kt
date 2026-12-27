package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.FoundMusic
import io.github.efrul.ozersheli.platform.LibraryItem
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.ModeAnswer
import io.github.efrul.ozersheli.platform.MusicKind
import io.github.efrul.ozersheli.platform.MusicNames
import io.github.efrul.ozersheli.platform.MusicPlayers
import io.github.efrul.ozersheli.platform.MusicShelves
import io.github.efrul.ozersheli.platform.PhoneSongs
import io.github.efrul.ozersheli.platform.PlayerApp
import io.github.efrul.ozersheli.platform.PlayerLink
import io.github.efrul.ozersheli.platform.PlayerNow
import io.github.efrul.ozersheli.platform.Repeat
import io.github.efrul.ozersheli.platform.SaidName
import io.github.efrul.ozersheli.platform.Screens
import kotlinx.coroutines.delay

/**
 * `music.start { name, kind?, order?, player? }`: plays an artist, an album, a playlist or a folder (`kind`, the ids of
 * [MusicKind]), or with `order` (`shuffle`, `in_order`) anything of that name → `done`, `kind`, `title`, `player` and
 * `text` ("מנגן את האלבום הופעה חיה ב-Musicolet."). It finds the name in the library that the player shows, plays it
 * without opening a screen, and waits to hear that it plays. Several of one name, or none, are `items` to choose from.
 * A player that shows no library is given the songs themselves when it takes them, or is asked in words, and on its own
 * screen when it cannot be reached without one. A folder that the player has no way to is played by another player that
 * has, and the answer says so.
 *
 * A name and nothing more is what every player takes by itself: the pack sends it, and here it only gets the words of
 * the answer.
 */
class MusicStart(private val players: MusicPlayers) : Builtin {
    override val id = "music.start"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val name = Args.string(args, "name") ?: return BuiltinResult.fail("music.start: missing name")
        val kind = MusicKind.of(Args.string(args, "kind"))
        val shuffle = when (Args.string(args, "order")) {
            "shuffle" -> true
            "in_order" -> false
            else -> null
        }
        if (context.dryRun || (kind == null && shuffle == null)) {
            val text = "ביקשתי מהנגן לנגן ${MusicLines.named(kind, name)}."
            return BuiltinResult(data = mapOf("done" to true, "text" to text))
        }
        val app = players.choose(Args.string(args, "player")) ?: return BuiltinResult.fail("music.start: no_player")
        val request = MusicRequest(app, name, kind, shuffle)
        begin(request)?.let { return it.result }
        // Only the files say what is in a folder. An artist or an album is asked for in words without them.
        if (kind == MusicKind.FOLDER && players.missing(app) != null) return BuiltinResult.fail(MusicLines.NO_FILES)
        return byAnother(request)?.result ?: byScreen(request)
    }

    /** An answer of a player, and whether what was asked for was [found] in it. */
    private class Told(val result: BuiltinResult, val found: Boolean = true)

    /** Plays it with no screen; null when the player does not let the assistant, or does not start. */
    private suspend fun begin(asked: MusicRequest): Told? {
        val link = players.connect(asked.app) ?: return null
        return try {
            fromLibrary(link, asked)
        } finally {
            link.close()
        }
    }

    private suspend fun fromLibrary(link: PlayerLink, asked: MusicRequest): Told? {
        val shelves = MusicShelves(link)
        val found = when {
            asked.kind == null -> shelves.findAny(asked.name)

            // "הפלייליסט שלי": any of them, and with one alone it is that one.
            asked.name in WHOSE -> shelves.shelf(asked.kind)?.map { FoundMusic(asked.kind, it, score = 1.0) }

            else -> shelves.find(asked.kind, asked.name)
        }.orEmpty()
        found.singleOrNull()?.let { return start(link, shelves, asked, it) }
        if (found.isNotEmpty()) return Told(MusicLines.which(asked, found))
        // A shelf without it: the player would not find it in words either. An empty one may be of a player that did
        // not look for its songs yet.
        val shelf = asked.kind?.let { shelves.shelf(it) }.orEmpty()
        if (shelf.isEmpty()) return inWords(link, asked)
        return Told(MusicLines.none(asked, shelves.near(asked.name, shelf)), found = false)
    }

    private suspend fun start(link: PlayerLink, shelves: MusicShelves, asked: MusicRequest, one: FoundMusic): Told? {
        val inside = shelves.inside(one.item)
        // Nothing but folders in the folder, and no row that plays them all.
        if (one.kind == MusicKind.FOLDER && !one.item.plays && inside.isNotEmpty() && inside.none { it.plays }) {
            return Told(MusicLines.which(asked, inside.map { FoundMusic(MusicKind.FOLDER, it, one.score) }))
        }
        val started = MusicStarter(link).start(one, shelves, asked.shuffle) ?: return null
        return Told(MusicLines.playing(asked, one, started))
    }

    /** Asks a player that shows no such shelf in words; null when it takes none, or none from the assistant. */
    private suspend fun inWords(link: PlayerLink, asked: MusicRequest): Told? {
        if (asked.kind == MusicKind.FOLDER || !players.trusted()) return null
        val starter = MusicStarter(link)
        // "הופעה חיה של הגפן" is first the album of that artist, and then an album by that whole name.
        val split = if (asked.kind == MusicKind.ALBUM) MusicKind.whose(asked.name) else emptyList()
        for ((name, by) in split + (asked.name to null)) {
            val before = link.now()
            if (!link.search(name, by, asked.kind)) return null
            val started = starter.hear(before, name, asked.kind, asked.shuffle) ?: continue
            return Told(MusicLines.playing(asked, null, started))
        }
        return Told(MusicLines.silent(asked), found = false)
    }

    /** Plays a folder that the chosen player does not show by another player, which does. */
    private suspend fun byAnother(asked: MusicRequest): Told? {
        if (asked.kind != MusicKind.FOLDER) return null
        var none: Told? = null
        for (app in players.others(asked.app)) {
            val told = begin(asked.copy(app = app)) ?: continue
            val answer = Told(MusicLines.insteadOf(asked.app, MusicKind.FOLDER, told.result), told.found)
            if (answer.found) return answer
            none = none ?: answer
        }
        return none
    }

    private suspend fun byScreen(asked: MusicRequest): BuiltinResult {
        val (app, name, kind) = asked
        if (kind == MusicKind.FOLDER || !app.search) {
            // Such a player takes nothing from an app that the user did not trust with the notifications.
            if (app.library && !players.trusted()) return BuiltinResult.fail(MusicLines.UNTRUSTED)
            val text = if (kind == MusicKind.FOLDER) {
                "${MusicLines.hides(app, kind).removeSuffix(".")}, ולכן אי אפשר לבקש ממנו תיקייה."
            } else {
                "${app.label} לא התחיל לנגן את $name."
            }
            return MusicLines.result(done = false, asked, text)
        }
        val opened = players.open(app, name, null, kind)
        if (opened == Screens.Opened.NO) return BuiltinResult.fail(Screens.NO_NOTIFICATIONS)
        val order = asked.shuffle?.let { if (opened == Screens.Opened.NOW) orderOnScreen(asked, it) else ModeAnswer.NO }
        return MusicLines.sent(asked, order).copy(waiting = opened == Screens.Opened.BY_TAP)
    }

    /** Sets the order once the player that was opened plays, as it takes no such command before. */
    private suspend fun orderOnScreen(asked: MusicRequest, shuffle: Boolean): ModeAnswer {
        if (!players.trusted()) return ModeAnswer.NO
        repeat(OPENS_STEPS) {
            delay(OPENS_STEP_MS)
            val link = players.connect(asked.app)
            try {
                if (link?.now()?.playing == true) return link.shuffle(shuffle)
            } finally {
                link?.close()
            }
        }
        return ModeAnswer.NO
    }

    private companion object {
        /** What is said in place of a name. */
        val WHOSE = setOf("שלי", "שלנו")

        const val OPENS_STEP_MS = 500L
        const val OPENS_STEPS = 10
    }
}

/**
 * `music.find { name, kind?, order?, player? }`: what a name to play is of → `kind`, or `search` when only the player can
 * tell. "השיר…" and "שירים של…" say it, and "שיר של" an artist is their songs. A name alone is what the player has by it;
 * when it has several, or none, it is what the user usually means ("ברירות מחדל"), and without that it is asked.
 */
class MusicFind(private val players: MusicPlayers, private val names: MusicNames? = null) : Builtin {
    override val id = "music.find"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val name = Args.string(args, "name") ?: return BuiltinResult.fail("music.find: missing name")
        val ordered = Args.string(args, "order") != null
        val usual = MusicKind.of(Args.string(args, "kind"))
        val said = usual.takeIf { "kind" !in context.kept }
        // In random order it is many songs, whatever a name alone usually is.
        if (ordered && said == null) return found(null, search = false)
        if (context.dryRun) return found(usual, search = usual == null)
        if (said != null && said != MusicKind.SONG && said != MusicKind.ARTIST) return found(said)
        val app = players.choose(Args.string(args, "player")) ?: return found(usual, search = usual == null)
        val has = look(app, name, usual).let { if (said == MusicKind.SONG) it intersect SONGS else it }
        return when {
            has.size == 1 -> found(has.single())
            usual != null -> found(usual.takeIf { it in has || has.isEmpty() } ?: has.first())
            context.mayAsk -> BuiltinResult(ok = false, error = "music.find: what is it?", asks = "kind")
            else -> found(has.firstOrNull(), search = has.isEmpty())
        }
    }

    private suspend fun look(app: PlayerApp, name: String, usual: MusicKind?): Set<MusicKind> {
        val link = players.connect(app) ?: return emptySet()
        return try {
            val shelves = MusicShelves(link)
            names?.saw(shelves.shelf(MusicKind.ARTIST).orEmpty().map { it.title })
            shelves.kinds(name, usual)
        } finally {
            link.close()
        }
    }

    private fun found(kind: MusicKind?, search: Boolean = false) =
        BuiltinResult(data = mapOf("kind" to kind?.id, "search" to search))

    private companion object {
        /** What "a song" can be of: itself, or an artist ("שיר של…"). */
        val SONGS = setOf(MusicKind.SONG, MusicKind.ARTIST)
    }
}

/** What was asked of [app]. */
internal data class MusicRequest(
    val app: PlayerApp,
    val name: String,
    val kind: MusicKind?,
    /** In random order, or not; null leaves the player as it is. */
    val shuffle: Boolean?,
)

/** What plays once it started. */
internal data class Started(
    /** Whether the player says of what it plays that it is what was asked for; otherwise it only took up something. */
    val named: Boolean = true,
    /** The player goes on after it with songs that are not of what was asked. */
    val goesOn: Boolean = false,
    /** For an artist that the player could not be asked for: the album of theirs that plays. */
    val album: String? = null,
    /** What became of the order that was asked for with it. */
    val order: ModeAnswer? = null,
)

/**
 * Starts something of a library and listens for it. A player may take one way and not another, and says nothing of a
 * request that it ignores, so each way is tried in turn until what plays is what was asked for.
 */
internal class MusicStarter(private val link: PlayerLink) {
    suspend fun start(found: FoundMusic, shelves: MusicShelves, shuffle: Boolean?): Started? {
        val item = found.item
        val inside = shelves.inside(item)
        val all = inside.firstOrNull { it.isAllOf(item) }
        val songs = inside.filter { it.plays && it != all }
        val titles = songs.mapTo(HashSet()) { it.title }
        val first = if (shuffle == true) songs.randomOrNull() ?: all else all ?: songs.firstOrNull()
        // All that is in a folder may begin with what is in another folder inside it, whose songs are not listed here.
        val any = first != null && first == all
        val isIt = { now: PlayerNow -> now.playing && isOf(now, found, titles) }
        var album: String? = null
        val whole: suspend () -> Boolean = { item.plays.also { if (it) link.play(item.id) } }
        val song: suspend () -> Boolean = { first?.let { link.play(it.id) } != null }
        val words: suspend () -> Boolean = {
            found.kind != MusicKind.FOLDER && link.search(found.name, null, found.kind)
        }
        if (!link.tells) {
            // Nobody hears what became of it, so it is only asked, and once.
            return if (whole() || song()) Started(named = false, order = shuffle?.let { ModeAnswer.NO }) else null
        }
        // The last way to an artist whose albums are all that the player shows: one of them.
        val oneAlbum: suspend () -> Boolean = {
            val albums = inside.filter { it.opens && found.kind == MusicKind.ARTIST }
            val one = if (shuffle == true) albums.randomOrNull() else albums.firstOrNull()
            album = one?.title
            one?.let { shelves.inside(it).firstOrNull { song -> song.plays } }?.let { link.play(it.id) } != null
        }
        val before = link.now()
        val took = listOf(whole, song, words, oneAlbum).any { way ->
            way() && hears { now -> now.isNewSince(before) && (isIt(now) || (any && now.playing)) }
        }
        // It played before it was asked for, and the player did not start it again.
        if (!took && !isIt(link.now())) return null
        val order = shuffle?.let(link::shuffle)
        val goesOn = !any && titles.isNotEmpty() && link.now().queue.orEmpty().any { it !in titles }
        return Started(goesOn = goesOn, album = album, order = order)
    }

    /** Listens to a player that was asked for [name] in words; null when it did not start anything for it. */
    suspend fun hear(before: PlayerNow, name: String, kind: MusicKind?, shuffle: Boolean?): Started? {
        val took = hears { now -> now.playing && now.isNewSince(before) && isNamed(now, name, kind) != false }
        val now = link.now()
        val named = now.playing && isNamed(now, name, kind) == true
        if (!took && !named && !(now.playing && now.isNewSince(before))) return null
        return Started(named, order = shuffle?.let(link::shuffle))
    }

    /** Whether what plays [now] is of what was [found]: a song that is in it, or by what the song says of itself. */
    private fun isOf(now: PlayerNow, found: FoundMusic, titles: Set<String>): Boolean = when (found.kind) {
        MusicKind.ARTIST -> isNamed(now, found.name, found.kind) == true
        MusicKind.SONG -> now.title == found.name
        MusicKind.ALBUM -> now.title in titles || now.album == found.name
        else -> now.title in titles
    }

    /** Whether what plays [now] is [name], by what it says of itself; null when that says nothing of such a kind. */
    private fun isNamed(now: PlayerNow, name: String, kind: MusicKind?): Boolean? {
        fun isIn(vararg said: String?): Boolean {
            val names = said.filterNotNull()
            // Asked in words, a player finds "ההופעה של הגפן" in "הגפן - ההופעה".
            return names.any { SaidName.score(name, it) >= SaidName.MIN } ||
                names.flatMap(HebrewText::contentWords).containsAll(
                    HebrewText.contentWords(name).ifEmpty {
                        listOf("")
                    },
                )
        }
        return when (kind) {
            MusicKind.ARTIST -> isIn(now.artist)
            MusicKind.ALBUM -> isIn(now.album, now.artist)
            MusicKind.SONG -> isIn(now.title)
            MusicKind.PLAYLIST, MusicKind.FOLDER -> null
            null -> if (isIn(now.title, now.artist, now.album)) true else null
        }
    }

    private suspend fun hears(isIt: (PlayerNow) -> Boolean): Boolean {
        repeat(LISTEN_STEPS) { step ->
            val now = link.now()
            if (isIt(now)) return true
            // "No search results": it will not start by waiting. What it said before it was asked is let to pass.
            if (now.failed && step >= SETTLES) return false
            delay(LISTEN_STEP_MS)
        }
        return isIt(link.now())
    }

    private companion object {
        /** Often, since the answer waits for it: whoever asked hears the song already. */
        const val LISTEN_STEP_MS = 40L
        const val LISTEN_STEPS = 112
        const val SETTLES = 25
    }
}

/**
 * `music.library { kind, by?, name?, player? }`: the artists, albums, playlists or folders of a player → `count`, `items` (at
 * most [MusicLines.MAX_ROWS], each with a request that plays it), `player`, `ask` and `text`. With `by`, the albums of
 * one artist, and with `name` whether there is one of that name. When the player does not show them, they are those of another player that does, and the text says so.
 */
class MusicLibrary(private val players: MusicPlayers) : Builtin {
    override val id = "music.library"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val kind = MusicKind.of(Args.string(args, "kind")) ?: return BuiltinResult.fail("music.library: missing kind")
        val by = Args.string(args, "by")
        val app = players.choose(Args.string(args, "player")) ?: return BuiltinResult.fail("music.library: no_player")
        Args.string(args, "name")?.let { return named(app, kind, it) }
        val own = shelf(app, kind, by)
        if (own == null && players.missing(app) != null) return BuiltinResult.fail(MusicLines.NO_FILES)
        val (from, items) = own?.let { app to it }
            ?: players.others(app).firstNotNullOfOrNull { other ->
                shelf(other, kind, by)?.ifEmpty { null }?.let { other to it }
            }
            ?: return MusicLines.list(app, MusicLines.hides(app, kind, by), emptyList(), 0, null)
        val named = items.sortedBy { MusicLines.rank(it.title) }
        val here = hebrewPrefix("ב", from.label)
        val whose = if (by == null) "" else " של $by"
        val there = when (items.size) {
            0 -> "אין ${kind.many}$whose $here."
            1 -> "יש ${kind.one}${if (kind == MusicKind.FOLDER) " אחת" else " אחד"}$whose $here: ${items[0].title}."
            else -> "יש ${items.size} ${kind.many}$whose $here: ${MusicLines.few(named.map { it.title })}."
        }
        val text = if (from == app) there else "$there ${MusicLines.hides(app, kind)}"
        val ask = when (items.size) {
            0 -> null
            1 -> kind.request(items[0].title) + "?"
            else -> "לנגן ${kind.oneOfThem}?"
        }
        return MusicLines.list(from, text, MusicLines.rows(kind, named), items.size, ask)
    }

    /** Whether [first] has a [kind] called [name], or another player when it does not show them. */
    private suspend fun named(first: PlayerApp, kind: MusicKind, name: String): BuiltinResult {
        var none: BuiltinResult? = null
        for (app in listOf(first) + players.others(first)) {
            val link = players.connect(app)
            val shelves = link?.let(::MusicShelves)
            val told = try {
                shelves?.find(kind, name)?.let { found ->
                    found.ifEmpty { null }?.let { has(app, kind, name, it.map { one -> one.item }) }
                        ?: MusicLines.none(MusicRequest(app, name, kind, null), near(shelves, kind, name))
                }
            } finally {
                link?.close()
            }
            if (told == null) {
                if (app == first && players.missing(app) != null) return BuiltinResult.fail(MusicLines.NO_FILES)
                continue
            }
            if ((told.data["count"] as? Int ?: 0) > 0 || app == first) return told
            none = none ?: told
        }
        return none ?: MusicLines.list(first, MusicLines.hides(first, kind), emptyList(), 0, null)
    }

    private suspend fun near(shelves: MusicShelves, kind: MusicKind, name: String): List<LibraryItem> {
        val shelf = if (kind == MusicKind.FOLDER) shelves.folders() else shelves.shelf(kind)
        return shelves.near(name, shelf.orEmpty())
    }

    private fun has(app: PlayerApp, kind: MusicKind, name: String, items: List<LibraryItem>): BuiltinResult {
        val here = hebrewPrefix("ב", app.label)
        val one = items.singleOrNull()
        val text = if (one != null) {
            "כן, יש $here ${kind.one} בשם ${one.title}."
        } else {
            "יש ${items.size} ${kind.many} כאלה $here: ${MusicLines.few(items.map { it.title })}."
        }
        val ask = if (one != null) kind.request(one.title) + "?" else "לנגן ${kind.oneOfThem}?"
        return MusicLines.list(app, text, MusicLines.rows(kind, items), items.size, ask)
    }

    /** What [app] shows of [kind], or null when it does not. */
    private suspend fun shelf(app: PlayerApp, kind: MusicKind, by: String?): List<LibraryItem>? {
        val link = players.connect(app) ?: return null
        return try {
            val shelves = MusicShelves(link)
            val all = if (kind == MusicKind.FOLDER) shelves.folders() else shelves.shelf(kind)
            when {
                by == null || all.isNullOrEmpty() -> all

                // Not every player says whose each album is.
                all.none { !it.detail.isNullOrBlank() } -> null

                else -> all.filter { SaidName.score(by, it.detail.orEmpty()) >= SaidName.MIN }
            }
        } finally {
            link.close()
        }
    }
}

/**
 * `music.mode { mode, on?, player? }`: the order and the repeating of a player → `done`, `player` and `text`. `mode` is
 * `shuffle`, `in_order`, `repeat_one` (the song) or `repeat_all`; `on: off` turns it off. A player that has only a
 * button of its own for it gets that button pressed, and the answer says so, since nobody tells which way it went.
 */
class MusicMode(private val players: MusicPlayers) : Builtin {
    override val id = "music.mode"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val mode = Args.string(args, "mode") ?: return BuiltinResult.fail("music.mode: missing mode")
        val on = Args.bool(args, "on") ?: true
        val text = when (mode) {
            "shuffle" -> if (on) "סדר אקראי הופעל" else "סדר אקראי כבוי"
            "in_order" -> "מכאן לפי הסדר"
            "repeat_one" -> if (on) "השיר הזה יחזור על עצמו" else "החזרה כבויה"
            "repeat_all" -> if (on) "הרשימה תחזור על עצמה" else "החזרה כבויה"
            else -> return BuiltinResult.fail("music.mode: unknown mode '$mode'")
        }
        if (context.dryRun) return BuiltinResult(data = mapOf("done" to true, "text" to "$text."))
        val app = players.choose(Args.string(args, "player")) ?: return BuiltinResult.fail("music.mode: no_player")
        // Without the trust many players ignore such a command and say nothing, so it is not told as done.
        if (!players.trusted()) return BuiltinResult.fail(MusicLines.UNTRUSTED)
        val link = players.connect(app)
        val answer = try {
            when (mode) {
                "shuffle" -> link?.shuffle(on)
                "in_order" -> link?.shuffle(false)
                "repeat_one" -> link?.repeat(if (on) Repeat.ONE else Repeat.NONE)
                else -> link?.repeat(if (on) Repeat.ALL else Repeat.NONE)
            }
        } finally {
            link?.close()
        } ?: ModeAnswer.AWAY
        val here = hebrewPrefix("ב", app.label)
        val said = when (answer) {
            ModeAnswer.SET -> "$text $here."
            ModeAnswer.PRESSED -> "לחצתי על הכפתור $here. אפשר לבקש שוב כדי להחליף."
            ModeAnswer.NO -> "${app.label} לא נותן לעוזר לשנות את זה."
            ModeAnswer.AWAY -> "${app.label} לא מנגן עכשיו. אחרי שמתחילים לנגן בו אפשר לבקש שוב."
        }
        val done = answer == ModeAnswer.SET || answer == ModeAnswer.PRESSED
        return BuiltinResult(data = mapOf("done" to done, "player" to app.label, "text" to said))
    }
}

/** How music is told of. */
internal object MusicLines {
    /** The most rows that an answer shows. */
    const val MAX_ROWS = 20

    /** The player takes commands only from an app with notification access, which the card then asks for. */
    val UNTRUSTED = PLAYER + MissingAccess.reason(AndroidNotifications.ACCESS)

    /** The assistant has to see the music files for it, which the card then asks for. */
    val NO_FILES = PLAYER + MissingAccess.reason(PhoneSongs.ACCESS)

    /** What the reason of a failure that is about a player starts with. */
    const val PLAYER = "player: "
    private const val FEW = 3

    /** Several of these can have one name, and what is under it tells them apart. */
    private val WITH_DETAIL = setOf(MusicKind.ALBUM, MusicKind.FOLDER, MusicKind.SONG)
    private const val PLAY = "לנגן "

    /** "את האלבום הופעה חיה", "שירים של הגפן", or the name alone. */
    fun named(kind: MusicKind?, name: String): String = kind?.request(name)?.removePrefix(PLAY) ?: "את $name"

    /** Names in Hebrew, then other letters, and last those that begin with a digit or a sign ("1", "?יום יפה"). */
    fun rank(name: String): Int {
        val first = name.trim().firstOrNull() ?: return 2
        return if (first in 'א'..'ת') {
            0
        } else if (first.isLetter()) {
            1
        } else {
            2
        }
    }

    fun few(names: List<String>): String {
        if (names.size <= FEW + 1) return hebrewJoin(names)
        return names.take(FEW).joinToString(", ") + " ועוד ${names.size - FEW}"
    }

    fun rows(kind: MusicKind, items: List<LibraryItem>): List<Map<String, Any?>> = items.take(MAX_ROWS).map { item ->
        val by = item.detail?.takeIf { it.isNotBlank() && kind in WITH_DETAIL }
        val twice = by != null && items.count { it.title == item.title } > 1
        mapOf(
            "name" to item.title,
            "detail" to item.detail.orEmpty(),
            "request" to kind.request(item.title, by.takeIf { twice }),
        )
    }

    /** What plays: [found] in the library, or what was [asked] for in words. */
    fun playing(asked: MusicRequest, found: FoundMusic?, started: Started): BuiltinResult {
        if (!started.named) return sent(asked, started.order)
        val name = found?.name ?: asked.name
        val kind = found?.kind ?: asked.kind
        val text = buildString {
            // "החדש של הגפן" says whose it is by itself.
            val album = started.album?.let { MusicKind.ALBUM.request(it, name.takeIf { by -> by !in it }) }
            append("מנגן ${album?.removePrefix(PLAY) ?: named(kind, name)} ${hebrewPrefix("ב", asked.app.label)}")
            append("${inOrder(asked, started.order)}.")
            if (started.goesOn) append(" אחרי השיר הזה הנגן ממשיך ברשימה שלו.")
            append(notInOrder(started.order))
        }
        return result(done = true, asked, text, title = name, kind = kind)
    }

    /** A player that was asked, and does not say whether what it plays is it. */
    fun sent(asked: MusicRequest, order: ModeAnswer?): BuiltinResult {
        val from = hebrewPrefix("מ", asked.app.label)
        val text = "ביקשתי $from לנגן ${named(asked.kind, asked.name)}${inOrder(asked, order)}.${notInOrder(order)}"
        return result(done = true, asked, text)
    }

    /** A player that was asked in words, and went on as before. */
    fun silent(asked: MusicRequest): BuiltinResult {
        val what = (asked.kind ?: MusicKind.SONG).one
        val text = "${asked.app.label} לא התחיל לנגן ${named(asked.kind, asked.name)}. אולי אין בו $what בשם הזה."
        return result(done = false, asked, text)
    }

    private fun inOrder(asked: MusicRequest, order: ModeAnswer?): String = when {
        order != ModeAnswer.SET -> ""
        asked.shuffle == true -> " בסדר אקראי"
        else -> " לפי הסדר"
    }

    private fun notInOrder(order: ModeAnswer?): String = when (order) {
        ModeAnswer.NO, ModeAnswer.AWAY -> " את הסדר משנים בנגן עצמו."
        ModeAnswer.PRESSED -> " לחצתי גם על כפתור הסדר שלו."
        ModeAnswer.SET, null -> ""
    }

    /** Nothing of that name, and the ones that are [near] it. */
    fun none(asked: MusicRequest, near: List<LibraryItem>): BuiltinResult {
        val kind = asked.kind ?: MusicKind.SONG
        val text = "לא מצאתי ${kind.one} בשם ${asked.name} ${hebrewPrefix("ב", asked.app.label)}."
        val none = result(done = false, asked, text)
        if (near.isEmpty()) return none
        return none.copy(data = none.data + ("items" to rows(kind, near)) + ("ask" to "לנגן ${kind.oneOfThem}?"))
    }

    /** Why [answer] is of another player than [app], which was asked. */
    fun insteadOf(app: PlayerApp, kind: MusicKind, answer: BuiltinResult): BuiltinResult =
        answer.copy(data = answer.data + ("text" to "${answer.data["text"]} ${hides(app, kind)}"))

    fun hides(app: PlayerApp, kind: MusicKind, by: String? = null): String {
        val what = if (by == null) "את ה${kind.many} שלו" else "של מי כל ${kind.one}"
        return "${app.label} לא מראה לעוזר $what."
    }

    fun which(asked: MusicRequest, found: List<FoundMusic>): BuiltinResult {
        val kind = found.first().kind
        val which = if (kind == MusicKind.FOLDER) "איזו" else "איזה"
        val question = result(done = false, asked, "$which ${kind.one} לנגן?", kind = kind)
        val rows = rows(kind, found.map { it.item })
        return question.copy(data = question.data + ("items" to rows))
    }

    fun result(done: Boolean, asked: MusicRequest, text: String, title: String? = null, kind: MusicKind? = asked.kind) =
        BuiltinResult(
            data = buildMap {
                put("done", done)
                kind?.let { put("kind", it.id) }
                title?.let { put("title", it) }
                put("player", asked.app.label)
                put("items", emptyList<Any>())
                put("text", text)
            },
        )

    fun list(app: PlayerApp, text: String, rows: List<Map<String, Any?>>, count: Int, ask: String?) = BuiltinResult(
        data = mapOf("count" to count, "player" to app.label, "items" to rows, "ask" to ask, "text" to text),
    )
}
