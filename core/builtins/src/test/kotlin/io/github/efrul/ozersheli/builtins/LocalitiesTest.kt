package io.github.efrul.ozersheli.builtins

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalitiesTest {
    @Test
    fun `the bundled list has Hebrew names for the cities people live in`() {
        val names = Localities.all.map { it.name }.toSet()
        assertTrue(Localities.all.size > 1000, "${Localities.all.size} localities")
        for (city in listOf("ירושלים", "חיפה", "בני ברק", "אלעד", "בית שמש", "מודיעין עילית", "ביתר עילית", "אופקים")) {
            assertTrue(city in names, city)
        }
        // No niqqud or direction marks left in names.
        assertTrue(Localities.all.none { it.name.any { c -> c in '\u0591'..'\u05C7' || c == '\u200f' } })
    }

    @Test
    fun `names GeoNames has wrong are the ones in use, with Hebrew punctuation`() {
        val names = Localities.all.map { it.name }.toSet()
        for (fixed in listOf("מטולה", "ג׳לג׳וליה", "טייבה", "רהט", "אום אל-פחם", "כפר חב״ד", "ניר ח״ן", "שלומית")) {
            assertTrue(fixed in names, fixed)
        }
        // "גלגל" stays: it is also the settlement in the Jordan Valley.
        for (wrong in listOf("מטלה", "א טיבה", "ניר 58", "פארדיס")) {
            assertTrue(wrong !in names, wrong)
        }
        // Geresh and gershayim, not typewriter or curly quotes; no digits.
        assertTrue(Localities.all.none { it.name.any { c -> c in "'\"’”" || c.isDigit() } })
    }

    @Test
    fun `the nearest locality and its distance`() {
        // The Western Wall: Jerusalem's point is about 1 km away.
        val near = Localities.nearest(31.7767, 35.2345)!!
        assertEquals("ירושלים", near.locality.name)
        assertTrue(near.distanceKm < 3, "${near.distanceKm}")
        // Tel Aviv to Jerusalem is about 54 km as the crow flies.
        val km = Localities.distanceKm(32.0809, 34.7806, 31.7690, 35.2163)
        assertTrue(km in 50.0..58.0, "$km")
    }

    @Test
    fun `parse skips comments and broken lines`() {
        val parsed = Localities.parse("# header\nא\t31.5\t35.1\t100\nשבור\nב\t31.6\t35.2\n")
        assertEquals(listOf(Locality("א", 31.5, 35.1, 100), Locality("ב", 31.6, 35.2, 0)), parsed)
    }
}
