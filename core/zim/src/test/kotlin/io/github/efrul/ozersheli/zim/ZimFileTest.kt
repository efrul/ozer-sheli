package io.github.efrul.ozersheli.zim

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.EOFException
import java.io.File
import kotlin.random.Random

/** A [ZimSource] in memory, for files that are made to be broken. */
class BytesSource(private val bytes: ByteArray) : ZimSource {
    override val size: Long get() = bytes.size.toLong()

    override fun read(position: Long, target: ByteArray, length: Int) {
        if (position < 0 || position + length > bytes.size) throw EOFException()
        bytes.copyInto(target, 0, position.toInt(), position.toInt() + length)
    }

    override fun close() = Unit
}

class ZimFileTest {
    @TempDir
    lateinit var folder: File

    private val long = "אבג ".repeat(50_000)

    private fun writer(
        packing: ZimWriter.Packing = ZimWriter.Packing.ZSTD,
        version: Pair<Int, Int> = 6 to 3,
        longOffsets: Boolean = false,
    ) = ZimWriter(packing, version, longOffsets)
        .article("אלף", "<p>1</p>").article("בית שמש", "<p>2</p>").article("גימל", long).article("דלת", "<p>4</p>")
        .article("הא", "<p>5</p>").redirect("ראשון", "אלף").redirect("עוד ראשון", "ראשון")
        .metadata("Title", "אנציקלופדיה לבדיקה").metadata("Language", "heb")

    private fun ZimFile.text(path: String) = content(find(path)!!).decodeToString()

    @Test
    fun `reads every way of packing`() {
        for (packing in ZimWriter.Packing.entries) {
            for (longOffsets in listOf(false, true)) {
                val file = writer(packing, longOffsets = longOffsets).writeTo(File(folder, "$packing$longOffsets.zim"))
                ZimFile.open(ChannelSource.of(file)).use { zim ->
                    assertEquals("<p>1</p>", zim.text("אלף"), "$packing")
                    assertEquals("<p>2</p>", zim.text("בית_שמש"), "$packing")
                    assertEquals(long, zim.text("גימל"), "$packing")
                    assertEquals("<p>5</p>", zim.text("הא"), "$packing")
                    assertEquals("אנציקלופדיה לבדיקה", zim.metadata("Title"))
                    assertNull(zim.metadata("Date"))
                }
            }
        }
    }

    @Test
    fun `a position before the file is an error of the file`() {
        val file = File(folder, "short.zim").apply { writeBytes(ByteArray(100)) }
        ChannelSource.of(file).use { source ->
            assertThrows(EOFException::class.java) { source.read(-8, ByteArray(8), 8) }
        }
    }

    @Test
    fun `files from before 2021 keep the articles in A and the titles in a list`() {
        val zim = ZimFile.open(BytesSource(writer(ZimWriter.Packing.XZ, version = 5 to 0).bytes()))
        assertEquals('A', zim.articles)
        assertEquals("<p>2</p>", zim.text("בית_שמש"))
        assertEquals("בית_שמש", zim.findTitle("בית שמש")?.path)
        assertNull(zim.findTitle("בית"))
    }

    @Test
    fun `finds by path, by title and by beginning`() {
        val zim = ZimFile.open(BytesSource(writer().article("שם אחר", "x", path = "page/17.html").bytes()))
        assertEquals("page/17.html", zim.findTitle("שם אחר")?.path)
        assertNull(zim.find("שם_אחר"))
        assertNull(zim.find(""))
        assertNull(zim.find("תתת"))
        assertEquals(listOf("בית_שמש"), zim.startingWith("בי", 5).map { it.path })
        assertEquals(listOf("בית_שמש"), zim.startingWith("ב", 1).map { it.path })
        assertEquals(emptyList<ZimEntry>(), zim.startingWith("בכ", 5))
    }

    @Test
    fun `follows redirects, and not in circles`() {
        val zim = ZimFile.open(BytesSource(writer().redirect("חתול", "עכבר").redirect("עכבר", "חתול").bytes()))
        assertEquals("<p>1</p>", zim.text("עוד_ראשון"))
        assertEquals("אלף", zim.resolve(zim.find("עוד_ראשון")!!).title)
        assertThrows(ZimException::class.java) { zim.text("חתול") }
    }

    @Test
    fun `a long name is read whole`() {
        val name = "שם ארוך מאוד ".repeat(40).trim()
        val zim = ZimFile.open(BytesSource(writer().article(name, "<p>ארוך</p>").bytes()))
        assertEquals(name, zim.find(name.replace(' ', '_'))?.title)
    }

    @Test
    fun `refuses what is not a whole ZIM file`() {
        val bytes = writer().bytes()
        assertThrows(ZimException::class.java) { ZimFile.open(BytesSource(ByteArray(0))) }
        assertThrows(ZimException::class.java) { ZimFile.open(BytesSource("not a zim file".repeat(20).toByteArray())) }
        for (part in listOf(100, bytes.size / 2, bytes.size - 1)) {
            assertThrows(ZimException::class.java, { ZimFile.open(BytesSource(bytes.copyOf(part))) }, "$part bytes")
        }
        assertThrows(ZimException::class.java) { ZimFile.open(BytesSource(bytes.copyOf().also { it[4] = 9 })) }
    }

    @Test
    fun `a damaged file fails and does not hang, crash or fill the memory`() {
        val whole = writer().bytes()
        val random = Random(6)
        var opened = 0
        repeat(3_000) {
            val bytes = whole.copyOf()
            repeat(1 + random.nextInt(12)) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            try {
                val zim = ZimFile.open(BytesSource(bytes))
                opened++
                for (path in listOf("אלף", "גימל", "עוד_ראשון")) zim.find(path)?.let(zim::content)
                zim.findTitle("בית שמש")
                Encyclopedia(zim).find("בית שמש")
            } catch (_: java.io.IOException) {
                // What a damaged file is expected to give.
            }
        }
        assertTrue(opened > 100)
    }

    @Test
    fun `an entry knows what it is`() {
        val zim = ZimFile.open(BytesSource(writer().file("תמונה.png", "image/png", byteArrayOf(1, 2, 3)).bytes()))
        val picture = assertNotNull(zim.find("תמונה.png")).let { zim.find("תמונה.png")!! }
        assertEquals("image/png", picture.mime)
        assertEquals(listOf<Byte>(1, 2, 3), zim.content(picture).toList())
        assertEquals(Lookup.Nothing, Encyclopedia(zim).find("תמונה.png"))
    }

    @Test
    fun `entries beside each other are read together`() {
        var reads = 0
        val bytes = (1..500).fold(ZimWriter()) { file, i -> file.article("ערך $i", "<p>$i</p>") }.bytes()
        val file = BytesSource(bytes)
        val counted = object : ZimSource by file {
            override fun read(position: Long, target: ByteArray, length: Int) {
                reads++
                file.read(position, target, length)
            }
        }
        val zim = ZimFile.open(counted)
        reads = 0
        assertEquals(500, zim.startingWith("ערך", 1000).size)
        assertTrue(reads <= bytes.size / (16 * 1024) + 1, "$reads")
        assertEquals("<p>7</p>", zim.content(zim.find("ערך 7") ?: zim.find("ערך_7")!!).decodeToString())
    }
}
