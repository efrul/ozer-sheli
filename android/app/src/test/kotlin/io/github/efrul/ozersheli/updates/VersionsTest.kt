package io.github.efrul.ozersheli.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    private fun v(text: String) = requireNotNull(SemVer.parse(text)) { text }

    @Test
    fun `orders versions by SemVer precedence`() {
        // The example of SemVer 2.0 §11, in ascending order.
        val ordered = listOf(
            "1.0.0-alpha",
            "1.0.0-alpha.1",
            "1.0.0-alpha.beta",
            "1.0.0-beta",
            "1.0.0-beta.2",
            "1.0.0-beta.11",
            "1.0.0-rc.1",
            "1.0.0",
        ).map(::v)
        assertEquals(ordered, ordered.shuffled(java.util.Random(7)).sorted())
        assertTrue(v("0.10.0") > v("0.9.9"))
        assertTrue(v("0.2.0-beta.1") < v("0.2.0"))
        assertEquals(v("1.2.3"), v("v1.2.3+build.5"))
        assertEquals(v("0.2.0"), v("0.2.0-rc.1").release())
    }

    @Test
    fun `refuses what is not a version`() {
        listOf("", "1", "1.2", "1.2.x", "01.2.3", "1.2.3-", "a.b.c", "99999999999.0.0").forEach {
            assertNull(it, SemVer.parse(it))
        }
    }

    @Test
    fun `engine ranges as the catalog writes them`() {
        fun inRange(range: String, version: String) = v(version) in requireNotNull(EngineRange.parse(range)) { range }

        assertTrue(inRange(">=0.1.0", "0.1.0"))
        assertTrue(inRange(">= 0.1.0", "2.0.0"))
        assertFalse(inRange(">=0.2.0", "0.1.0"))
        assertTrue(inRange(">=0.1.0 <1.0.0", "0.9.9"))
        assertFalse(inRange(">=0.1.0 <1.0.0", "1.0.0"))
        assertTrue(inRange("^0.2.0", "0.2.5"))
        assertFalse(inRange("^0.2.0", "0.3.0"))
        assertTrue(inRange("^1.2.0", "1.9.0"))
        assertFalse(inRange("^1.2.0", "2.0.0"))
        assertTrue(inRange("~1.2.3", "1.2.9"))
        assertFalse(inRange("~1.2.3", "1.3.0"))
        assertTrue(inRange("*", "0.0.1"))
        assertTrue(inRange("0.1.0", "0.1.0"))
        assertFalse(inRange("0.1.0", "0.1.1"))
        assertTrue(inRange(">=2.0.0 || <0.2.0", "0.1.0"))
        assertFalse(inRange(">=2.0.0 || <0.2.0", "1.0.0"))
        listOf("", ">=", "banana", ">=0.1", "=>0.1.0").forEach { assertNull(it, EngineRange.parse(it)) }
    }

    @Test
    fun `versionCode follows the release scheme, so a higher code is a newer version`() {
        // ADR-0012: MAJOR·1,000,000 + MINOR·10,000 + PATCH·100 + (alpha N | beta 30+N | rc 60+N | final 99).
        val codes = mapOf("0.1.0" to 10099L, "0.2.0-alpha.3" to 20003L, "0.2.0-beta.1" to 20031L, "0.2.0" to 20099L)
        assertEquals(
            codes.keys.map(::v).sorted(),
            codes.entries.sortedBy { it.value }.map { v(it.key) },
        )
    }
}
