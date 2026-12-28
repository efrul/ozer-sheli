package io.github.efrul.ozersheli.zim

import com.github.luben.zstd.ZstdInputStreamNoFinalizer
import org.tukaani.xz.XZInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/** The file is not a ZIM file, is damaged, or was packed in a way that this reader does not know. */
class ZimException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** One entry of a ZIM file: an article, a picture, or a name that leads to another entry ([redirect]). */
data class ZimEntry(
    val index: Int,
    /** What kind of thing it is: `C` content, `M` facts about the file. In files from before 2021, `A` is an article. */
    val namespace: Char,
    /** Its name in links, with `_` in place of spaces in Wikipedia. */
    val path: String,
    /** Its title; [path] when the file has no other. */
    val title: String,
    /** The index of the entry this one leads to. */
    val redirect: Int? = null,
    val mime: String? = null,
    internal val cluster: Int = 0,
    internal val blob: Int = 0,
)

/**
 * Reads a ZIM file, the format of Kiwix for Wikipedia without a network (https://wiki.openzim.org/wiki/ZIM_file_format),
 * from where it is. Names are found by a binary search in the file, so opening it is immediate and nothing is kept in
 * memory, whatever its size.
 *
 * The file came from outside, so nothing in it is trusted: a position, a length or a chain of redirects that cannot be
 * is a [ZimException], and so is a part that is too large to be an article.
 */
class ZimFile private constructor(private val source: ZimSource, private val header: Header) : Closeable by source {
    private class Header(
        val major: Int,
        val entries: Int,
        val clusters: Int,
        val paths: Long,
        val titles: Long,
        val clusterStarts: Long,
        val mimes: List<String>,
        val mainPage: Int?,
        /** Where the clusters end: at the checksum, or at the end of a file without one. */
        val end: Long,
    )

    /** The entries in the order of their titles: a list of indexes in the file, or null when the file has none. */
    private class TitleOrder(val start: Long, val count: Int)

    /** How many entries the file has: articles, pictures, redirects and the rest. */
    val entryCount: Int get() = header.entries

    /** The namespace of the articles: `C` in the format of today, `A` in files from before 2021. */
    val articles: Char by lazy {
        // Version 6.1 put everything of the user in C. A file says it best by what it has.
        val at = firstAtOrAfter('C', "")
        if (header.major >= FIRST_WITH_C && at < entryCount && entry(at).namespace == 'C') 'C' else 'A'
    }

    private val titleOrder: TitleOrder? by lazy { readTitleOrder() }

    /** The entry at [index], in the order of namespaces and paths. */
    fun entry(index: Int): ZimEntry {
        check(index in 0 until entryCount) { "no entry $index" }
        val at = source.numbers(header.paths + index * POINTER, POINTER).long
        val bytes = strings(at)
        val mime = bytes.short.toInt() and 0xffff
        bytes.get() // the length of extra parameters, which nobody writes
        val namespace = (bytes.get().toInt() and 0xff).toChar()
        bytes.int // the revision, always 0
        if (mime == REDIRECT) {
            val target = bytes.int
            check(target in 0 until entryCount) { "a redirect to $target" }
            val path = bytes.string()
            return ZimEntry(index, namespace, path, bytes.string().ifEmpty { path }, redirect = target)
        }
        val content = mime < FIRST_WITHOUT_CONTENT
        val cluster = if (content) bytes.int else 0
        val blob = if (content) bytes.int else 0
        val path = bytes.string()
        val title = bytes.string().ifEmpty { path }
        return ZimEntry(index, namespace, path, title, null, header.mimes.getOrNull(mime), cluster, blob)
    }

    /** The entry with exactly this [path], or null. */
    fun find(path: String, namespace: Char = articles): ZimEntry? {
        val index = firstAtOrAfter(namespace, path)
        return if (index < entryCount) entry(index).takeIf { it.namespace == namespace && it.path == path } else null
    }

    /** Up to [limit] entries whose paths start with [prefix], in their order in the file. */
    fun startingWith(prefix: String, limit: Int, namespace: Char = articles): List<ZimEntry> {
        val first = firstAtOrAfter(namespace, prefix)
        return (first until minOf(entryCount.toLong(), first.toLong() + limit).toInt()).asSequence()
            .map(::entry)
            .takeWhile { it.namespace == namespace && it.path.startsWith(prefix) }
            .toList()
    }

    /** An entry of the articles' namespace, any of them: also a picture or a redirect. Null when it has none. */
    fun any(random: Random): ZimEntry? {
        val first = firstAtOrAfter(articles, "")
        val end = firstAtOrAfter(articles + 1, "")
        return if (first < end) entry(random.nextInt(first, end)) else null
    }

    /** The entry with exactly this [title], which in some files is not its path, or null. */
    fun findTitle(title: String): ZimEntry? {
        val order = titleOrder ?: return null
        val wanted = title.toByteArray()
        // In a file from before 2021 the list has every namespace, one after another.
        val index = firstOf(order.count) { at ->
            val entry = titled(order, at)
            if (entry.namespace != articles) entry.namespace.compareTo(articles) else compare(entry.title, wanted)
        }
        return if (index < order.count) titled(order, index).takeIf { it.title == title } else null
    }

    /** What [entry] leads to, through every redirect; the entry itself when it is not one. */
    fun resolve(entry: ZimEntry): ZimEntry {
        var at = entry
        repeat(MAX_REDIRECTS) {
            at = entry(at.redirect ?: return at)
        }
        throw ZimException("'${entry.path}' goes round in circles")
    }

    /** The content of [entry], after its redirects. */
    fun content(entry: ZimEntry): ByteArray {
        val target = resolve(entry)
        if (target.mime == null) throw ZimException("'${target.path}' has no content")
        return blob(target.cluster, target.blob)
    }

    /** The page the file opens with, or null. */
    fun mainPage(): ZimEntry? = header.mainPage?.let(::entry)

    /** What the file says of itself: `Title`, `Language`, `Date`, `Name`, `Flavour`, `Description`, `Source`. */
    fun metadata(name: String): String? = find(name, METADATA)
        ?.let { runCatching { content(it).decodeToString().trim() }.getOrNull() }
        ?.ifEmpty { null }

    // ---- clusters

    /** Part [number] of [cluster], which is unpacked from its start and only until the end of that part. */
    private fun blob(cluster: Int, number: Int): ByteArray {
        check(cluster in 0 until header.clusters) { "no cluster $cluster" }
        val pointers = header.clusterStarts + cluster * POINTER
        val start = source.numbers(pointers, POINTER).long
        val end = if (cluster + 1 < header.clusters) source.numbers(pointers + POINTER, POINTER).long else header.end
        // The clusters are not always one after another, so the start of the next one is only a guess at the end.
        val limit = if (end > start) end else header.end
        check(start in HEADER until limit) { "cluster $cluster starts at $start" }
        val info = source.numbers(start, 1).get().toInt()
        val width = if (info and EXTENDED != 0) Long.SIZE_BYTES else Int.SIZE_BYTES
        return try {
            unpack(info and COMPRESSION, SourceStream(source, start + 1, limit)).use { it.part(number, width) }
        } catch (e: ZimException) {
            throw e
        } catch (e: IOException) {
            throw ZimException("cluster $cluster does not unpack", e)
        }
    }

    private fun unpack(compression: Int, packed: InputStream): InputStream = when (compression) {
        0, 1 -> packed
        XZ -> XZInputStream(packed, XZ_MEMORY_KB)
        ZSTD -> ZstdInputStreamNoFinalizer(packed)
        else -> throw ZimException("compression $compression is not known")
    }

    /** A cluster is the offsets of its parts, each [width] bytes, and then the parts. */
    private fun InputStream.part(number: Int, width: Int): ByteArray {
        fun offset(): Long = exactly(width).let { if (width == Long.SIZE_BYTES) it.long else it.int.toLong() }
        val first = offset()
        val count = first / width - 1
        check(first % width == 0L && number in 0 until count) { "no part $number of $count" }
        skipExactly((number - 1).coerceAtLeast(0).toLong() * width)
        val from = if (number == 0) first else offset()
        val to = offset()
        check(from >= first && to >= from) { "a part from $from to $to" }
        check(to - from <= MAX_CONTENT) { "a part of ${to - from} bytes" }
        // What was read: the offsets up to the one after this part.
        skipExactly(from - (number + 2L) * width)
        return exactly((to - from).toInt()).array()
    }

    private fun InputStream.exactly(length: Int): ByteBuffer {
        val bytes = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val count = read(bytes, filled, length - filled)
            if (count < 0) throw ZimException("a cluster ends in the middle")
            filled += count
        }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun InputStream.skipExactly(length: Long) {
        val scrap = ByteArray(minOf(length, SCRAP.toLong()).toInt())
        var left = length
        while (left > 0) {
            val count = read(scrap, 0, minOf(left, scrap.size.toLong()).toInt())
            if (count < 0) throw ZimException("a cluster ends in the middle")
            left -= count
        }
    }

    // ---- names

    /** The first entry that is not before [path] in [namespace]; [entryCount] when all are. */
    private fun firstAtOrAfter(namespace: Char, path: String): Int {
        val wanted = path.toByteArray()
        return firstOf(entryCount) { at ->
            val entry = entry(at)
            if (entry.namespace != namespace) entry.namespace.compareTo(namespace) else compare(entry.path, wanted)
        }
    }

    /** The first of [count] places in order whose [order] is not negative. */
    private inline fun firstOf(count: Int, order: (Int) -> Int): Int {
        var low = 0
        var high = count
        while (low < high) {
            val middle = (low + high) ushr 1
            if (order(middle) < 0) low = middle + 1 else high = middle
        }
        return low
    }

    /** The order of names in the file: by their bytes in UTF-8, which is not always the order of Java strings. */
    private fun compare(name: String, wanted: ByteArray): Int {
        val bytes = name.toByteArray()
        for (i in 0 until minOf(bytes.size, wanted.size)) {
            val difference = (bytes[i].toInt() and 0xff) - (wanted[i].toInt() and 0xff)
            if (difference != 0) return difference
        }
        return bytes.size - wanted.size
    }

    private fun titled(order: TitleOrder, at: Int): ZimEntry =
        entry(source.numbers(order.start + at.toLong() * Int.SIZE_BYTES, Int.SIZE_BYTES).int)

    private fun readTitleOrder(): TitleOrder? {
        if (header.titles in HEADER until source.size) return TitleOrder(header.titles, entryCount)
        // The files of today keep it as an entry, and only when it is not packed can it be searched where it is.
        val list = find(TITLE_ORDER, INDEXES) ?: return null
        val pointers = header.clusterStarts + list.cluster * POINTER
        val start = source.numbers(pointers, POINTER).long
        val info = source.numbers(start, 1).get().toInt()
        if (info and COMPRESSION > 1) return null
        val width = if (info and EXTENDED != 0) Long.SIZE_BYTES else Int.SIZE_BYTES
        val offsets = source.numbers(start + 1 + list.blob.toLong() * width, 2 * width)
        fun offset() = if (width == Long.SIZE_BYTES) offsets.long else offsets.int.toLong()
        val from = offset()
        val to = offset()
        val count = (to - from) / Int.SIZE_BYTES
        return TitleOrder(start + 1 + from, count.toInt()).takeIf { count in 1..entryCount && from > 0 }
    }

    /** What is at [position], long enough for the names of most entries, and more of it when one does not end there. */
    private fun strings(position: Long): ByteBuffer {
        check(position in HEADER until source.size) { "an entry at $position" }
        var length = ENTRY
        while (true) {
            val available = minOf(length.toLong(), source.size - position).toInt()
            val bytes = source.numbers(position, available)
            val fixed = if (available < Int.SIZE_BYTES) available else fixedLength(bytes)
            val ends = (fixed until available).asSequence().filter { bytes.get(it) == 0.toByte() }.take(2).count()
            if (ends == 2) return bytes
            if (available < length || length >= MAX_ENTRY) throw ZimException("an entry without an end at $position")
            length *= 4
        }
    }

    /** How long an entry is before its two names. */
    private fun fixedLength(bytes: ByteBuffer): Int = when (bytes.getShort(0).toInt() and 0xffff) {
        REDIRECT -> 12
        in FIRST_WITHOUT_CONTENT until REDIRECT -> 8
        else -> 16
    }

    private fun ByteBuffer.string(): String {
        val start = position()
        var end = start
        while (get(end) != 0.toByte()) end++
        position(end + 1)
        return String(array(), start, end - start, Charsets.UTF_8)
    }

    companion object {
        private const val MAGIC = 0x044D495A
        private const val HEADER = 80L
        private const val POINTER = Long.SIZE_BYTES
        private const val FIRST_WITH_C = 6
        private const val METADATA = 'M'
        private const val INDEXES = 'X'
        private const val TITLE_ORDER = "listing/titleOrdered/v1"

        /** The numbers in place of a kind of content: a redirect, and two that old files had for what was deleted. */
        private const val REDIRECT = 0xffff
        private const val FIRST_WITHOUT_CONTENT = 0xfffd

        private const val COMPRESSION = 0x0f
        private const val EXTENDED = 0x10
        private const val XZ = 4
        private const val ZSTD = 5
        private const val XZ_MEMORY_KB = 64 * 1024

        private const val ENTRY = 256
        private const val MAX_ENTRY = 64 * 1024
        private const val MAX_MIMES = 64 * 1024
        private const val MAX_REDIRECTS = 8
        private const val MAX_CONTENT = 16 * 1024 * 1024
        private const val SCRAP = 16 * 1024

        /**
         * Opens the file in [source]. Throws [ZimException] when it is not a ZIM file, or not a whole one: a download
         * that stopped in the middle ends before its header says. The source is then left open, for whoever opened it.
         */
        fun open(source: ZimSource): ZimFile {
            check(source.size > HEADER) { "too short" }
            val bytes = source.numbers(0, HEADER.toInt())
            check(bytes.int == MAGIC) { "not a ZIM file" }
            val major = bytes.short.toInt()
            bytes.short // the minor version
            bytes.position(24)
            val entries = bytes.int
            val clusters = bytes.int
            val paths = bytes.long
            val titles = bytes.long
            val clusterStarts = bytes.long
            val mimes = bytes.long
            val main = bytes.int
            bytes.int // the layout page, which nobody uses
            val checksum = bytes.long
            check(major in 5..6) { "version $major" }
            check(entries > 0 && clusters > 0) { "empty" }
            val lists = listOf(mimes to 1L, paths to entries * 8L, clusterStarts to clusters * 8L)
            if (lists.any { (start, length) -> start < HEADER || start > source.size - length }) {
                throw ZimException("the file is not whole")
            }
            val whole = mimes < HEADER || checksum == 0L || checksum <= source.size - CHECKSUM
            if (!whole) throw ZimException("the file is not whole")
            return ZimFile(
                BlockSource(source),
                Header(
                    major = major,
                    entries = entries,
                    clusters = clusters,
                    paths = paths,
                    titles = titles,
                    clusterStarts = clusterStarts,
                    mimes = mimes(source, mimes),
                    mainPage = main.takeIf { it in 0 until entries },
                    end = if (checksum in HEADER..source.size) checksum else source.size,
                ),
            )
        }

        private const val CHECKSUM = 16

        private fun mimes(source: ZimSource, position: Long): List<String> {
            var length = 1024
            while (true) {
                val available = minOf(length.toLong(), source.size - position).toInt()
                val text = String(source.numbers(position, available).array(), Charsets.ISO_8859_1)
                val end = text.indexOf("\u0000\u0000")
                if (end >= 0) return text.substring(0, end).split('\u0000')
                if (available < length || length >= MAX_MIMES) throw ZimException("a list of types without an end")
                length *= 4
            }
        }

        private inline fun check(ok: Boolean, what: () -> String) {
            if (!ok) throw ZimException(what())
        }
    }
}
