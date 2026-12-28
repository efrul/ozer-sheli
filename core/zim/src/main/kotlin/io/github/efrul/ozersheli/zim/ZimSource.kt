package io.github.efrul.ozersheli.zim

import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * The bytes of a ZIM file, read from where the file is: it can be of gigabytes, so it is never copied or loaded whole.
 * Reads of different threads do not disturb each other.
 */
interface ZimSource : Closeable {
    /** How many bytes the file has. */
    val size: Long

    /** Fills [target] with the bytes at [position]. Throws [EOFException] when the file ends before. */
    fun read(position: Long, target: ByteArray, length: Int = target.size)
}

/** A [ZimSource] of an open [channel]: a file, or the descriptor Android gives for a document that was picked. */
class ChannelSource(private val channel: FileChannel) : ZimSource {
    override val size: Long = channel.size()

    override fun read(position: Long, target: ByteArray, length: Int) {
        // A damaged file gives any position, and the channel takes a negative one for a mistake of ours.
        if (position < 0) throw EOFException("the file has no position $position")
        val buffer = ByteBuffer.wrap(target, 0, length)
        while (buffer.hasRemaining()) {
            val count = channel.read(buffer, position + buffer.position())
            if (count < 0) throw EOFException("the file ends at $size, before ${position + length}")
        }
    }

    override fun close() = channel.close()

    companion object {
        fun of(file: File): ChannelSource = ChannelSource(file.inputStream().channel)
    }
}

/**
 * [source], with the few blocks of it that were read last kept in memory. A search for a name reads thousands of entries
 * of a few dozen bytes that lie one beside another, and on a phone each reading of a file that was picked goes through the
 * process that gave it.
 */
internal class BlockSource(private val source: ZimSource) : ZimSource by source {
    private val blocks = object : LinkedHashMap<Long, ByteArray>(BLOCKS, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = size > BLOCKS
    }

    override fun read(position: Long, target: ByteArray, length: Int) {
        // A long reading is of an article, and is not repeated. What is out of the file is refused by the source itself.
        if (length >= BLOCK || position < 0 || position > size - length) return source.read(position, target, length)
        var done = 0
        while (done < length) {
            val at = position + done
            val block = block(at / BLOCK)
            val from = (at % BLOCK).toInt()
            val count = minOf(length - done, block.size - from)
            block.copyInto(target, done, from, from + count)
            done += count
        }
    }

    private fun block(number: Long): ByteArray {
        synchronized(blocks) { blocks[number] }?.let { return it }
        val start = number * BLOCK
        val read = ByteArray(minOf(BLOCK.toLong(), size - start).toInt())
        source.read(start, read)
        synchronized(blocks) { blocks[number] = read }
        return read
    }

    private companion object {
        const val BLOCK = 16 * 1024
        const val BLOCKS = 32
    }
}

/** [length] bytes at [position], as little-endian numbers, which is how ZIM writes them. */
internal fun ZimSource.numbers(position: Long, length: Int): ByteBuffer {
    val bytes = ByteArray(length)
    read(position, bytes)
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
}

/** The bytes from [start] to [end] as a stream, for the decompressors. */
internal class SourceStream(private val source: ZimSource, start: Long, private val end: Long) : InputStream() {
    private var position = start
    private val buffer = ByteArray(BUFFER)
    private var from = 0
    private var until = 0

    override fun read(): Int = if (fill()) buffer[from++].toInt() and 0xff else -1

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!fill()) return -1
        val count = minOf(length, until - from)
        buffer.copyInto(target, offset, from, from + count)
        from += count
        return count
    }

    private fun fill(): Boolean {
        if (from < until) return true
        val count = minOf(BUFFER.toLong(), end - position).toInt()
        if (count <= 0) return false
        source.read(position, buffer, count)
        position += count
        from = 0
        until = count
        return true
    }

    private companion object {
        const val BUFFER = 32 * 1024
    }
}
