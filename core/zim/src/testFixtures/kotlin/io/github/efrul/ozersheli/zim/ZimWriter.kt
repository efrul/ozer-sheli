package io.github.efrul.ozersheli.zim

import com.github.luben.zstd.Zstd
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Writes small ZIM files for the tests, by the specification (https://wiki.openzim.org/wiki/ZIM_file_format) and not by
 * the reader: articles, redirects and metadata, in clusters that are packed as asked.
 */
class ZimWriter(
    private val packing: Packing = Packing.ZSTD,
    private val version: Pair<Int, Int> = 6 to 3,
    private val longOffsets: Boolean = false,
    private val partsInCluster: Int = 2,
) {
    enum class Packing(val number: Int) { NONE(1), XZ(4), ZSTD(5) }

    private class Item(
        val namespace: Char,
        val path: String,
        val title: String,
        val mime: String?,
        val content: ByteArray,
        val to: String?,
    )

    private val items = mutableListOf<Item>()
    private val articles = if (version.first >= 6) 'C' else 'A'

    fun article(title: String, html: String, path: String = title.replace(' ', '_')) = apply {
        items += Item(articles, path, if (path == title) "" else title, "text/html", html.toByteArray(), null)
    }

    fun redirect(name: String, to: String) = apply {
        items += Item(articles, name.replace(' ', '_'), "", null, ByteArray(0), to.replace(' ', '_'))
    }

    fun file(path: String, mime: String, content: ByteArray, namespace: Char = articles) = apply {
        items += Item(namespace, path, "", mime, content, null)
    }

    fun metadata(name: String, value: String) = file(name, "text/plain", value.toByteArray(), 'M')

    fun writeTo(file: File): File = file.apply { writeBytes(bytes()) }

    fun bytes(): ByteArray {
        val order = compareBy<Item, String>(BY_BYTES) { it.namespace + it.path }
        val byTitle = items.filter {
            it.namespace == articles
        }.sortedWith(compareBy(BY_BYTES) { it.title.ifEmpty { it.path } })
        val sorted = items.sortedWith(order).toMutableList()
        if (version.first >= 6) {
            // The list of titles is itself an entry, of which only the place is known before it is written.
            sorted +=
                Item(
                    'X',
                    "listing/titleOrdered/v1",
                    "",
                    "application/octet-stream+zimlisting",
                    ByteArray(byTitle.size * 4),
                    null,
                )
            sorted.sortWith(order)
            val numbers = buffer(byTitle.size * 4).apply { byTitle.forEach { putInt(sorted.indexOf(it)) } }.array()
            numbers.copyInto(sorted.single { it.namespace == 'X' }.content)
        }
        val mimes = sorted.mapNotNull { it.mime }.distinct().sorted()
        val packed = sorted.filter { it.to == null && it.namespace != 'X' }.chunked(partsInCluster)
        val clusters = packed + sorted.filter { it.namespace == 'X' }.map { listOf(it) }

        val out = ByteArrayOutputStream()
        out.write(ByteArray(HEADER))
        val mimeList = out.size()
        mimes.forEach { out.write(it.toByteArray() + 0) }
        out.write(0)
        val entryStarts = sorted.map { item ->
            out.size().toLong().also { out.write(entry(item, sorted, mimes, clusters)) }
        }
        val paths = out.size()
        entryStarts.forEach { out.write(buffer(8).putLong(it).array()) }
        val titles = out.size()
        if (version.first < 6) {
            sorted.sortedWith(compareBy(BY_BYTES) { it.namespace + it.title.ifEmpty { it.path } })
                .forEach { out.write(buffer(4).putInt(sorted.indexOf(it)).array()) }
        }
        val clusterStarts = clusters.map { cluster ->
            out.size().toLong().also { out.write(cluster(cluster, if (cluster in packed) packing else Packing.NONE)) }
        }
        val clusterList = out.size()
        clusterStarts.forEach { out.write(buffer(8).putLong(it).array()) }
        val checksum = out.size()
        out.write(ByteArray(16))
        val header = buffer(HEADER)
            .putInt(0x044D495A).putShort(version.first.toShort()).putShort(version.second.toShort())
            .put(ByteArray(16))
            .putInt(sorted.size).putInt(clusters.size)
            .putLong(paths.toLong()).putLong(if (version.first < 6) titles.toLong() else -1L)
            .putLong(clusterList.toLong()).putLong(mimeList.toLong())
            .putInt(-1).putInt(-1).putLong(checksum.toLong())
        return out.toByteArray().also { header.array().copyInto(it) }
    }

    private fun entry(item: Item, all: List<Item>, mimes: List<String>, clusters: List<List<Item>>): ByteArray {
        val out = ByteArrayOutputStream()
        val head = buffer(if (item.to != null) 12 else 16)
        head.putShort(if (item.to != null) -1 else mimes.indexOf(item.mime).toShort()).put(0)
        head.put(item.namespace.code.toByte()).putInt(0)
        if (item.to != null) {
            head.putInt(all.indexOfFirst { it.namespace == item.namespace && it.path == item.to })
        } else {
            val cluster = clusters.indexOfFirst { item in it }
            head.putInt(cluster).putInt(clusters[cluster].indexOf(item))
        }
        out.write(head.array())
        out.write(item.path.toByteArray() + 0)
        out.write(item.title.toByteArray() + 0)
        return out.toByteArray()
    }

    private fun cluster(parts: List<Item>, packing: Packing): ByteArray {
        val width = if (longOffsets) 8 else 4
        val offsets = buffer((parts.size + 1) * width)
        var at = offsets.capacity().toLong()
        for (size in parts.map { it.content.size } + 0) {
            if (longOffsets) offsets.putLong(at) else offsets.putInt(at.toInt())
            at += size
        }
        val plain = offsets.array() + parts.fold(ByteArray(0)) { all, part -> all + part.content }
        val body = when (packing) {
            Packing.NONE -> plain

            Packing.XZ -> ByteArrayOutputStream().also {
                XZOutputStream(it, LZMA2Options()).use { xz -> xz.write(plain) }
            }.toByteArray()

            Packing.ZSTD -> Zstd.compress(plain)
        }
        return byteArrayOf((packing.number or if (longOffsets) 0x10 else 0).toByte()) + body
    }

    companion object {
        private const val HEADER = 80
        private val BY_BYTES =
            Comparator<String> { a, b -> java.util.Arrays.compareUnsigned(a.toByteArray(), b.toByteArray()) }

        private fun buffer(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    }
}
