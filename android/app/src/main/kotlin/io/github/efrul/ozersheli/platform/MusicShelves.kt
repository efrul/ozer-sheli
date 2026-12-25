package io.github.efrul.ozersheli.platform

/** Something that was found in a library: [item], how well what was said names it, and the [name] it was found by. */
data class FoundMusic(val kind: MusicKind, val item: LibraryItem, val score: Double, val name: String = item.title)

/**
 * The library of a player by its shelves: artists, albums, playlists, folders and songs. Every player builds it its own
 * way, as a car shows it, so the shelves are known by what they are called ([MusicKind.isShelf]).
 */
class MusicShelves(private val library: PlayerLink) {
    private val read = HashMap<String?, List<LibraryItem>>()

    private suspend fun items(parent: String?): List<LibraryItem> = read[parent]
        ?: if (read.size >= MAX_READS) emptyList() else library.items(parent).also { read[parent] = it }

    /** What is in [item], such as the songs of an album. */
    suspend fun inside(item: LibraryItem): List<LibraryItem> = if (item.opens) items(item.id) else emptyList()

    /** What is on the shelf of [kind], or null when the library has none: on top of it, or under "More". */
    suspend fun shelf(kind: MusicKind): List<LibraryItem>? {
        val top = items(null)
        top.firstOrNull(kind::isShelf)?.let { return items(it.id) }
        for (more in top.filter { it.opens && !isShelf(it) }) {
            items(more.id).firstOrNull(kind::isShelf)?.let { return items(it.id) }
        }
        return null
    }

    private fun isShelf(item: LibraryItem): Boolean = MusicKind.entries.any { it.isShelf(item) }

    /**
     * What is called [name] on the shelf of [kind], all that fit it best; null when there is no such shelf. "X של Y" is
     * also X whose artist is Y, and an album is also found by its artist alone. A playlist can also be on top of the
     * library, as "המועדפים" is, and a folder inside another.
     */
    suspend fun find(kind: MusicKind, name: String): List<FoundMusic>? {
        val shelf = shelf(kind)
        val top = items(null).filter { kind == MusicKind.PLAYLIST && it.opens && !isShelf(it) }
        if (shelf == null && top.isEmpty()) return null
        val items = shelf.orEmpty() + top
        val found = best(kind, name, items)
        return if (found.isEmpty() && kind == MusicKind.FOLDER) deeper(name, items) else found
    }

    /** What fits [name] best of all the shelves; a song only when nothing else does, since songs are many. */
    suspend fun findAny(name: String): List<FoundMusic> {
        val found = KINDS.flatMap { find(it, name).orEmpty() }
        val top = found.maxOfOrNull { it.score } ?: return find(MusicKind.SONG, name).orEmpty()
        val kind = found.first { it.score >= top - CLOSE }.kind
        return found.filter { it.kind == kind }
    }

    private suspend fun deeper(name: String, folders: List<LibraryItem>): List<FoundMusic> {
        var level = folders
        repeat(FOLDER_DEPTH) {
            level = level.flatMap { inside(it) }.filter { it.opens }
            best(MusicKind.FOLDER, name, level).ifEmpty { null }?.let { return it }
        }
        return emptyList()
    }

    private fun best(kind: MusicKind, name: String, items: List<LibraryItem>): List<FoundMusic> {
        val scored = items.filter { it.title.isNotBlank() }.map { score(kind, name, it) }
        val top = scored.maxOfOrNull { it.score }?.takeIf { it >= SaidName.MIN } ?: return emptyList()
        return scored.filter { it.score >= top - CLOSE }.distinctBy { it.item.title to it.item.detail }
    }

    private fun score(kind: MusicKind, name: String, item: LibraryItem): FoundMusic {
        val detail = item.detail.orEmpty()
        val whole = SaidName.score(name, item.title)
        val split = name.split(WHOSE).takeIf { it.size > 1 }?.let { parts ->
            (1 until parts.size).maxOf { i ->
                val title = parts.take(i).joinToString(WHOSE)
                val by = parts.drop(i).joinToString(WHOSE)
                minOf(SaidName.score(title, item.title), SaidName.score(by, detail))
            }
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

        const val WHOSE = " של "

        /** An album of that name goes before those of that artist, and they before one with the name inside its own. */
        const val BY_ARTIST = 0.95

        /** Scores this close are the same answer to the name. */
        const val CLOSE = 0.015

        const val FOLDER_DEPTH = 2

        /** Each shelf is a question to another app. */
        const val MAX_READS = 40
    }
}
