package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.nlu.HeardFix
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** "אמרתי נועם, לא נועה" ([HearingFix]), what is kept ([HearingList]), and taking one away ([HearingForget]). */
class HearingBuiltinsTest {
    private val kept = mutableListOf<HeardFix>()
    private val fixes = object : HearingFixes {
        override suspend fun all() = kept.toList()

        override suspend fun add(fix: HeardFix) {
            kept.removeAll { it.heard == fix.heard }
            kept.add(0, fix)
        }

        override suspend fun remove(fix: HeardFix) {
            kept.remove(fix)
        }
    }
    private val context = BuiltinContext(LocalDateTime.of(2026, 12, 27, 12, 0))
    private var last: String? = "תתקשרו לנועה"
    private val fix = HearingFix(fixes) { last }

    private suspend fun fix(heard: String, meant: String) =
        fix.invoke(mapOf("heard" to heard, "meant" to meant), context)

    @Test
    fun `a fix is kept, and the last request is offered again`() = runTest {
        val done = fix("נועה", "נועם")
        assertEquals(listOf(HeardFix("נועה", "נועם")), kept)
        assertEquals("תתקשרו לנועם", done.data["again"])

        last = "מה השעה"
        assertEquals("", fix("דנה", "דינה").data["again"])
        done.undo!!()
        assertEquals(listOf(HeardFix("דנה", "דינה")), kept)
    }

    @Test
    fun `undo brings back the fix that was there before`() = runTest {
        fix("נועה", "נועם")
        fix("נועה", "נעה").undo!!()
        assertEquals(listOf(HeardFix("נועה", "נועם")), kept)
    }

    @Test
    fun `the opposite of a fix takes it away`() = runTest {
        fix("נועה", "נועם")
        fix("נועם", "נועה")
        assertEquals(emptyList<HeardFix>(), kept)
    }

    @Test
    fun `the same word, and words that are nothing alike, are no fix`() = runTest {
        assertFalse(fix("נועם", "נועם").ok)
        assertFalse(fix("בא", "שאני").ok)
        assertEquals(emptyList<HeardFix>(), kept)
    }

    @Test
    fun `a number or a day is never a word that is always heard wrong`() = runTest {
        val said = listOf(
            "שש" to "שלוש",
            "בשש" to "בשלוש",
            "יום שישי" to "יום שלישי",
            "בשלישי" to "בשישי",
            "חמש" to "חמישים",
            "18" to "8",
        )
        for ((heard, meant) in said) assertFalse(heard, fix(heard, meant).ok)
        assertEquals(emptyList<HeardFix>(), kept)

        kept += HeardFix("שש", "שלוש")
        assertTrue("what was kept before can be taken away", fix("שלוש", "שש").ok)
        assertEquals(emptyList<HeardFix>(), kept)
    }

    @Test
    fun `a fix is forgotten by either of its words`() = runTest {
        fix("נועה", "נועם")
        fix("דנה", "דינה")
        val forget = HearingForget(fixes)
        val gone = forget.invoke(mapOf("word" to "נועם"), context)
        assertTrue(gone.ok)
        assertEquals(listOf(HeardFix("דנה", "דינה")), kept)
        assertFalse(forget.invoke(mapOf("word" to "רוני"), context).ok)
        gone.undo!!()
        assertEquals(2, HearingList(fixes).invoke(emptyMap(), context).data["count"])
    }
}
