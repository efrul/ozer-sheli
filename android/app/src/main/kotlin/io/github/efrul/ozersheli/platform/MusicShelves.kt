package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.data.repo.HebrewText
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Something that was found in a library: [item], how well what was said names it, and the [name] it was found by. */
data class FoundMusic(val kind: MusicKind, val item: LibraryItem, val score: Double, val name: String = item.title)

/**
 * The library of a player by its shelves: artists, albums, playlists, folders and songs. Every player builds it its own
 * way, as a car shows it, so the shelves are known by what they are called ([MusicKind.isShelf]).
 */
class MusicShelves(private val library: PlayerLink) {
    private val read = HashMap<String?, List<LibraryItem>>()

    private suspend fun items(parent: String?): List<LibraryItem> =
        read[parent] ?: library.items(parent).also { read[parent] = it }

    /** What is in [item], such as the songs of an album. */
    suspend fun inside(item: LibraryItem): List<LibraryItem> = if (item.opens) items(item.id) else emptyList()

    /** What is on the shelf of [kind], or null when the library has none: on top of it, or under "More". */
    suspend fun shelf(kind: MusicKind): List<LibraryItem>? {
        val top = items(null)
        val on = top.firstOrNull(kind::isShelf)
            ?: top.filter { it.opens && !isShelf(it) }.take(MAX_MORE)
                .firstNotNullOfOrNull { more -> items(more.id).firstOrNull(kind::isShelf) }
            ?: return null
        val shelf = items(on.id).filter { it.title.isNotBlank() && it.title != UNKNOWN }
        // Beside the folders there may be a row that plays them all.
        return if (kind == MusicKind.FOLDER && shelf.any { it.opens }) shelf.filter { it.opens } else shelf
    }

    private fun isShelf(item: LibraryItem): Boolean = MusicKind.entries.any { it.isShelf(item) }

    /**
     * The folders to choose from. Some players begin from the storage of the phone, with every folder inside another;
     * then these are all the ones that have songs in them.
     */
    suspend fun folders(): List<LibraryItem>? {
        val top = shelf(MusicKind.FOLDER) ?: return null
        if (top.size > STORAGES || !library.nested) return top
        val all = ArrayList<LibraryItem>()
        eachLevel(top) { level, look ->
            level.filterTo(all) { folder -> look(folder).any { it.plays && !it.isAllOf(folder) } }
            true
        }
        return all.ifEmpty { top }
    }

    /**
     * What is called [name] on the shelf of [kind], all that fit it best; null when there is no such shelf. "X של Y" is
     * also X whose artist is Y, and an album is also found by its artist alone. A playlist can also be on top of the
     * library, as "המועדפים" is, and a folder inside another.
     */
    suspend fun find(kind: MusicKind, name: String): List<FoundMusic>? {
        val shelf = shelf(kind)
        if (kind == MusicKind.FOLDER) return shelf?.let { folder(name, it) }
        val top = items(null).filter { kind == MusicKind.PLAYLIST && it.opens && !isShelf(it) }
        if (shelf == null && top.isEmpty()) return null
        return best(kind, name, shelf.orEmpty() + top)
    }

    /** What fits [name] best of all the shelves; a song only when nothing else does, since songs are many. */
    suspend fun findAny(name: String): List<FoundMusic> {
        val found = KINDS.flatMap { find(it, name).orEmpty() }
        val top = found.maxOfOrNull { it.score } ?: return find(MusicKind.SONG, name).orEmpty()
        val kind = found.first { it.score >= top - CLOSE }.kind
        return found.filter { it.kind == kind }
    }

    /**
     * What [name] can be, by the shelves it fits best on: an artist, an album, a playlist or a folder, and a song only
     * when it is none of them, or when it is what is [usual]. Folders inside others are gone over only when nothing else
     * has that very name, as each is a question to another app.
     */
    suspend fun kinds(name: String, usual: MusicKind? = null): Set<MusicKind> {
        if (usual == MusicKind.SONG && songs(name).isNotEmpty()) return setOf(MusicKind.SONG)
        val (folders, shelves) = KINDS.partition { it == MusicKind.FOLDER && library.nested && usual != it }
        var found = shelves.flatMap { find(it, name).orEmpty() }
        if (found.none { it.score >= SURE }) found = found + folders.flatMap { find(it, name).orEmpty() }
        val top = found.maxOfOrNull { it.score }
            ?: return if (songs(name).isEmpty()) emptySet() else setOf(MusicKind.SONG)
        return found.filter { it.score >= top - CLOSE }.mapTo(LinkedHashSet()) { it.kind }
    }

    /** The songs that are themselves called [name], and not all those of an artist of that name. */
    private suspend fun songs(name: String): List<FoundMusic> = find(MusicKind.SONG, name).orEmpty().filter {
        SaidName.score(name, it.item.title) >= SaidName.MIN ||
            it.isWhose(name)
    }

    private fun FoundMusic.isWhose(name: String): Boolean =
        MusicKind.whose(name).any { (title, _) -> SaidName.score(title, item.title) >= SaidName.MIN }

    /** The names on [shelf] that are somewhat like [name], the nearest first, or all of them when they are few. */
    fun near(name: String, shelf: List<LibraryItem>): List<LibraryItem> {
        if (shelf.size <= FEW) return shelf
        val words = HebrewText.contentWords(name).filter { it.length > 2 }
        fun like(title: String) =
            maxOf(SaidName.score(name, title), (words.maxOfOrNull { SaidName.score(it, title) } ?: 0.0) * ONE_WORD)
        return shelf.map { it to like(it.title) }.filter { it.second >= NEAR }.sortedByDescending { it.second }
            .take(FEW).map { it.first }
    }

    /** A folder is looked for in all the folders, the ones on top first, until it is there by its whole name. */
    private suspend fun folder(name: String, top: List<LibraryItem>): List<FoundMusic> {
        var found = emptyList<FoundMusic>()
        eachLevel(top) { level, _ ->
            val here = best(MusicKind.FOLDER, name, level)
            if (here.isNotEmpty() && here.first().score > (found.firstOrNull()?.score ?: 0.0)) found = here
            library.nested && found.none { it.score >= SURE }
        }
        return found
    }

    /** Goes over the folders on [top], then over those inside them and so on, while [more] and while there is time. */
    private suspend fun eachLevel(
        top: List<LibraryItem>,
        more: suspend (List<LibraryItem>, look: suspend (LibraryItem) -> List<LibraryItem>) -> Boolean,
    ) {
        val began = TimeSource.Monotonic.markNow()
        val look: suspend (LibraryItem) -> List<LibraryItem> = { folder ->
            if (began.elapsedNow() < LOOKS) inside(folder) else emptyList()
        }
        val seen = HashSet<String>()
        var level = top.filter { seen.add(it.id) }
        while (level.isNotEmpty() && more(level, look)) {
            level = level.flatMap { look(it) }.filter { it.opens && seen.add(it.id) }
        }
    }

    private fun best(kind: MusicKind, name: String, items: List<LibraryItem>): List<FoundMusic> {
        val scored = items.map { score(kind, name, it) }
        val top = scored.maxOfOrNull { it.score }?.takeIf { it >= SaidName.MIN } ?: return emptyList()
        return scored.filter { it.score >= top - CLOSE }.sortedByDescending { it.score }
            .distinctBy { it.item.title to it.item.detail }
    }

    private fun score(kind: MusicKind, name: String, item: LibraryItem): FoundMusic {
        val detail = item.detail.orEmpty()
        val whole = SaidName.score(name, item.title)
        val split = MusicKind.whose(name).maxOfOrNull { (title, by) ->
            minOf(SaidName.score(title, item.title), SaidName.score(by, detail))
        } ?: 0.0
        val best = maxOf(whole, split)
        return when (kind) {
            // Some players show an artist with one album as that album, with the artist under it.
            MusicKind.ARTIST -> SaidName.score(name, detail).let { by ->
                if (by > best) FoundMusic(kind, item, by, detail) else FoundMusic(kind, item, best)
            }

            MusicKind.ALBUM, MusicKind.SONG ->
                FoundMusic(kind, item, maxOf(best, SaidName.score(name, detail) * BY_ARTIST))

            else -> FoundMusic(kind, item, best)
        }
    }

    private companion object {
        /** The shelves that a name with no kind is looked for on. */
        val KINDS = listOf(MusicKind.ARTIST, MusicKind.ALBUM, MusicKind.PLAYLIST, MusicKind.FOLDER)

        /** What Android calls an album or an artist that a file does not name (`MediaStore.UNKNOWN_STRING`). */
        const val UNKNOWN = "<unknown>"

        /** An album of that name goes before those of that artist, and they before one with the name inside its own. */
        const val BY_ARTIST = 0.95

        /** Scores this close are the same answer to the name. */
        const val CLOSE = 0.015

        /** From here on it is the name itself, and not a part of a longer one. */
        const val SURE = 0.95

        /** A name that shares one word with what was said is only near it. */
        const val ONE_WORD = 0.8
        const val NEAR = 0.6

        /** As many as are easily chosen from. */
        const val FEW = 8

        /** Each shelf is a question to another app. */
        const val MAX_MORE = 10

        /** A phone has its own storage and a card or two. */
        const val STORAGES = 3

        /** How long to go over folders that are inside others. */
        val LOOKS = 4.seconds
    }
}
