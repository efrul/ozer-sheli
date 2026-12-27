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
