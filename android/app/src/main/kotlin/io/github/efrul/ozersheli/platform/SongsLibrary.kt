package io.github.efrul.ozersheli.platform

import io.github.efrul.ozersheli.data.repo.HebrewText

/**
 * A library of artists, albums and folders, made of the music [files] of the phone, for a player that shows its own to
 * nobody and takes a list of songs. Its shelves are as those of players are ([MusicKind.isShelf]), and [songs] are what
 * the player is given for one of them.
 */
class SongsLibrary(files: List<SongFile>) {
    // The key of each is made once: a phone may have many thousands, and sorting compares each many times.
    private val files = files.map { it to inOrder(it.path) }.sortedBy { it.second }.map { it.first }

    fun items(parent: String?): List<LibraryItem> = when (parent) {
        null -> MusicKind.entries.filter { it != MusicKind.PLAYLIST }.map { LibraryItem(it.id, it.many, opens = true) }

        MusicKind.ARTIST.id -> files.mapNotNull { it.artist }.distinct().sorted().map { all(MusicKind.ARTIST, it, it) }

        // Of copies of one album in several folders, the whole one is first.
        MusicKind.ALBUM.id -> files.filter { it.album != null }.groupBy { it.albumId }.entries
            .sortedByDescending { it.value.size }.map { (id, songs) ->
                val artist = songs.mapNotNull { it.artist }.distinct().singleOrNull()
                all(MusicKind.ALBUM, id.toString(), songs[0].album.orEmpty(), artist)
            }.sortedBy { it.title }

        MusicKind.FOLDER.id -> files.mapTo(LinkedHashSet()) { it.path.substringBeforeLast('/') + "/" }
            .flatMapTo(LinkedHashSet(), ::folders).map { path ->
                val outer = folders(path).lastOrNull()?.substringAfterLast('/')
                all(MusicKind.FOLDER, path, path.substringAfterLast('/'), outer)
            }.sortedBy { it.title }

        MusicKind.SONG.id -> files.map(::song)

        else -> songs(parent).map(::song)
    }

    /** The files of what [id] is, in the order that they play in. */
    fun songs(id: String): List<SongFile> {
        val name = id.substringAfter('/')
        return when (MusicKind.of(id.substringBefore('/'))) {
            MusicKind.ARTIST -> by(name).let { artists -> files.filter { it.artist in artists } }
                .sortedWith(compareBy({ it.album }, { it.track }))

            MusicKind.ALBUM -> files.filter { it.albumId.toString() == name }.sortedBy { it.track }

            MusicKind.FOLDER -> files.filter { it.path.startsWith("$name/") }

            MusicKind.SONG -> files.filter { it.id.toString() == name }

            MusicKind.PLAYLIST, null -> emptyList()
        }
    }

    /** The artist [name] as the files call them, also together with others: "הגפן", "הגפן, הדקל". */
    private fun by(name: String): Set<String> {
        fun words(names: String) = " ${HebrewText.normalize(names)} "
        return files.mapNotNullTo(HashSet()) { it.artist }.filterTo(HashSet()) { words(name) in words(it) }
    }

    private fun all(kind: MusicKind, id: String, title: String, detail: String? = null) =
        LibraryItem("${kind.id}/$id", title, detail, plays = true, opens = true)

    private fun song(file: SongFile) =
        LibraryItem("${MusicKind.SONG.id}/${file.id}", file.title, file.artist, plays = true)

    /** The folders that [path] is in, the outer ones first, without the storage itself. */
    private fun folders(path: String): List<String> {
        val storage = STORAGE.find(path)?.range?.last ?: 0
        return path.indices.filter { it > storage && path[it] == '/' }.map(path::take)
    }

    private companion object {
        val STORAGE = Regex("^/storage/(emulated/\\d+|[^/]+)/|^/")

        val NUMBER = Regex("\\d+")

        /** Numbers in a name go by what they are, so "שיעור 2" is before "שיעור 10". */
        fun inOrder(path: String): String = path.lowercase().replace(NUMBER) { it.value.padStart(9, '0') }
    }
}
