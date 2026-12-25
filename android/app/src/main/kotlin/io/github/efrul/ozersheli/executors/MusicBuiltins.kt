package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.FoundMusic
import io.github.efrul.ozersheli.platform.LibraryItem
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.ModeAnswer
import io.github.efrul.ozersheli.platform.MusicKind
import io.github.efrul.ozersheli.platform.MusicPlayers
import io.github.efrul.ozersheli.platform.MusicShelves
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
 * A player that shows no library is asked by the words, on its own screen.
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
        val link = players.connect(app) ?: return byScreen(request)
        return try {
            begin(link, request) ?: byScreen(request)
        } finally {
            link.close()
        }
    }

    /** Plays it from the library; null when the player has to be asked on its own screen. */
    private suspend fun begin(link: PlayerLink, asked: MusicRequest): BuiltinResult? {
        val shelves = MusicShelves(link)
        val found = when {
            asked.kind == null -> shelves.findAny(asked.name)

            // "הפלייליסט שלי": any of them, and with one alone it is that one.
            asked.name in WHOSE -> shelves.shelf(asked.kind)?.map { FoundMusic(asked.kind, it, score = 1.0) }

            else -> shelves.find(asked.kind, asked.name)
        }
        val one = found?.singleOrNull()
        return when {
            one != null -> {
                val started = MusicStarter(link, shelves).start(one, asked.shuffle)
                if (started != null) MusicLines.playing(asked, one, started) else null
            }

            !found.isNullOrEmpty() -> MusicLines.which(asked, found)

            // A shelf without it: the player would not find it on its own screen either. One that is empty may be of a
            // player that did not look for its songs yet.
            else -> asked.kind?.let { kind ->
                shelves.shelf(kind)?.ifEmpty { null }?.let { MusicLines.none(asked, kind, it) }
            }
        }
    }

    private suspend fun byScreen(asked: MusicRequest): BuiltinResult {
        val (app, name, kind) = asked
        if (kind == MusicKind.FOLDER || !app.search) {
            // Such a player takes nothing from an app that the user did not trust with the notifications.
            if (app.library && !players.trusted()) return BuiltinResult.fail(MusicLines.UNTRUSTED)
            val text = if (kind == MusicKind.FOLDER) {
                "${app.label} לא מראה לעוזר את התיקיות שלו, ולכן אי אפשר לבקש ממנו תיקייה."
            } else {
                "${app.label} לא התחיל לנגן את $name."
            }
            return MusicLines.result(done = false, asked, text)
        }
        val text = "ביקשתי ${hebrewPrefix("מ", app.label)} לנגן ${MusicLines.named(kind, name)}."
        return when (players.open(app, name, null, kind)) {
            Screens.Opened.NOW -> MusicLines.result(done = true, asked, text)
            Screens.Opened.BY_TAP -> MusicLines.result(done = true, asked, text).copy(waiting = true)
            Screens.Opened.NO -> BuiltinResult.fail(Screens.NO_NOTIFICATIONS)
        }
    }

    private companion object {
        /** What is said in place of a name. */
        val WHOSE = setOf("שלי", "שלנו")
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
    val now: PlayerNow,
    /** The player goes on after it with songs that are not of what was asked. */
    val goesOn: Boolean,
    /** For an artist that the player could not be asked for: the album of theirs that plays. */
    val album: String?,
    /** What became of the order that was asked for with it. */
    val order: ModeAnswer?,
)

/**
 * Starts something of a library and listens for it. A player may take one way and not another, and says nothing of a
 * request that it ignores, so each way is tried in turn until what plays is what was asked for.
 */
internal class MusicStarter(private val link: PlayerLink, private val shelves: MusicShelves) {
    suspend fun start(found: FoundMusic, shuffle: Boolean?): Started? {
        val item = found.item
        val inside = shelves.inside(item)
        val songs = inside.filter { it.plays }
        val titles = songs.mapTo(HashSet()) { it.title }
        val isIt = { now: PlayerNow -> now.playing && isOf(now, found, titles) }
        var album: String? = null
        val whole: suspend () -> Boolean = { item.plays.also { if (it) link.play(item.id) } }
        val song: suspend () -> Boolean = {
            val first = if (shuffle == true) songs.randomOrNull() else songs.firstOrNull()
            first?.let { link.play(it.id) } != null
        }
        val words: suspend () -> Boolean = {
            found.kind != MusicKind.FOLDER && link.search(found.name, null, found.kind)
        }
        // The last way to an artist whose albums are all that the player shows: one of them.
        val oneAlbum: suspend () -> Boolean = {
            val albums = inside.filter { it.opens }
            val one = if (shuffle == true) albums.randomOrNull() else albums.firstOrNull()
            album = one?.title
            one?.let { shelves.inside(it).firstOrNull { song -> song.plays } }?.let { link.play(it.id) } != null
        }
        val before = link.now()
        val took = listOf(whole, song, words, oneAlbum).any { way ->
            way() && hears { now -> isIt(now) && now.isNewSince(before) }
        }
        // It played before it was asked for, and the player did not start it again.
        if (!took && !isIt(link.now())) return null
        val order = shuffle?.let(link::shuffle)
        val now = link.now()
        val goesOn = titles.isNotEmpty() && now.queue.orEmpty().any { it !in titles }
        return Started(now, goesOn, album, order)
    }

    /** Whether what plays [now] is of what was [found]: a song that is in it, or by what the song says of itself. */
    private fun isOf(now: PlayerNow, found: FoundMusic, titles: Set<String>): Boolean = when (found.kind) {
        MusicKind.ARTIST -> now.artist?.let { SaidName.score(found.name, it) >= SaidName.MIN } == true
        MusicKind.SONG -> now.title == found.name
        MusicKind.ALBUM -> now.title in titles || now.album == found.name
        else -> now.title in titles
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
        const val LISTEN_STEP_MS = 250L
        const val LISTEN_STEPS = 18
        const val SETTLES = 4
    }
}

/**
 * `music.library { kind, by?, player? }`: the artists, albums, playlists or folders of a player → `count`, `items` (at
 * most [MusicLines.MAX_ROWS], each with a request that plays it), `player`, `ask` and `text`. With `by`, the albums of
 * one artist.
 */
class MusicLibrary(private val players: MusicPlayers) : Builtin {
    override val id = "music.library"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val kind = MusicKind.of(Args.string(args, "kind")) ?: return BuiltinResult.fail("music.library: missing kind")
        val by = Args.string(args, "by")
        val app = players.choose(Args.string(args, "player")) ?: return BuiltinResult.fail("music.library: no_player")
        val link = players.connect(app)
        val all = try {
            link?.let { MusicShelves(it).shelf(kind) }
        } finally {
            link?.close()
        }
        val here = hebrewPrefix("ב", app.label)
        if (all == null) {
            return MusicLines.list(app, "${app.label} לא מראה לעוזר את ה${kind.many} שלו.", emptyList(), 0, null)
        }
        val items = if (by == null) all else all.filter { SaidName.score(by, it.detail.orEmpty()) >= SaidName.MIN }
        val whose = if (by == null) "" else " של $by"
        val text = when (items.size) {
            0 -> "אין ${kind.many}$whose $here."
            1 -> "יש ${kind.one}${if (kind == MusicKind.FOLDER) " אחת" else " אחד"}$whose $here: ${items[0].title}."
            else -> "יש ${items.size} ${kind.many}$whose $here: ${MusicLines.few(items.map { it.title })}."
        }
        val ask = when (items.size) {
            0 -> null
            1 -> kind.request(items[0].title) + "?"
            else -> "לנגן ${kind.oneOfThem}?"
        }
        return MusicLines.list(app, text, MusicLines.rows(kind, items), items.size, ask)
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
        val link = players.connect(app) ?: return BuiltinResult.fail("music.mode: refused")
        val answer = try {
            when (mode) {
                "shuffle" -> link.shuffle(on)
                "in_order" -> link.shuffle(false)
                "repeat_one" -> link.repeat(if (on) Repeat.ONE else Repeat.NONE)
                else -> link.repeat(if (on) Repeat.ALL else Repeat.NONE)
            }
        } finally {
            link.close()
        }
        val here = hebrewPrefix("ב", app.label)
        val said = when (answer) {
            ModeAnswer.SET -> "$text $here."
            ModeAnswer.PRESSED -> "לחצתי על הכפתור $here. אפשר לבקש שוב כדי להחליף."
            ModeAnswer.NO -> "${app.label} לא נותן לעוזר לשנות את זה."
        }
        return BuiltinResult(data = mapOf("done" to (answer != ModeAnswer.NO), "player" to app.label, "text" to said))
    }
}

/** How music is told of. */
internal object MusicLines {
    /** The most rows that an answer shows. */
    const val MAX_ROWS = 20

    /** The player takes commands only from an app with notification access, which the card then asks for. */
    val UNTRUSTED = PLAYER + MissingAccess.reason(AndroidNotifications.ACCESS)

    /** What the reason of a failure that is about a player starts with. */
    const val PLAYER = "player: "
    private const val FEW = 3
    private const val PLAY = "לנגן "

    /** "את האלבום הופעה חיה", "שירים של הגפן", or the name alone. */
    fun named(kind: MusicKind?, name: String): String = kind?.request(name)?.removePrefix(PLAY) ?: "את $name"

    fun few(names: List<String>): String {
        if (names.size <= FEW + 1) return hebrewJoin(names)
        return names.take(FEW).joinToString(", ") + " ועוד ${names.size - FEW}"
    }

    fun rows(kind: MusicKind, items: List<LibraryItem>): List<Map<String, Any?>> = items.take(MAX_ROWS).map { item ->
        val by = item.detail?.takeIf { it.isNotBlank() && kind == MusicKind.ALBUM }
        val twice = by != null && items.count { it.title == item.title } > 1
        mapOf(
            "name" to item.title,
            "detail" to item.detail.orEmpty(),
            "request" to kind.request(item.title, by.takeIf { twice }),
        )
    }

    fun playing(asked: MusicRequest, found: FoundMusic, started: Started): BuiltinResult {
        val here = hebrewPrefix("ב", asked.app.label)
        val said = if (asked.shuffle == true) " בסדר אקראי" else " לפי הסדר"
        val order = if (started.order == ModeAnswer.SET) said else ""
        val text = buildString {
            // "החדש של הגפן" says whose it is by itself.
            val album = started.album?.let { MusicKind.ALBUM.request(it, found.name.takeIf { by -> by !in it }) }
            append("מנגן ${album?.removePrefix(PLAY) ?: named(found.kind, found.name)} $here$order.")
            if (started.goesOn) append(" אחרי השיר הזה הנגן ממשיך ברשימה שלו.")
            if (started.order == ModeAnswer.NO) append(" את הסדר משנים בנגן עצמו.")
        }
        return result(done = true, asked, text, title = found.name, kind = found.kind)
    }

    fun none(asked: MusicRequest, kind: MusicKind, shelf: List<LibraryItem>): BuiltinResult {
        val here = hebrewPrefix("ב", asked.app.label)
        val none = result(done = false, asked, "לא מצאתי ${kind.one} בשם ${asked.name} $here.")
        return none.copy(data = none.data + ("items" to rows(kind, shelf)) + ("ask" to "לנגן ${kind.oneOfThem}?"))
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
