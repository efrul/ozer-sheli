package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Zmanim "לפי המיקום": [ZmanimPlaces.at]. */
class ZmanimHereTest {
    private val israel = ZoneId.of("Asia/Jerusalem")

    @Test
    fun `in Israel the place is the locality, with its city's custom for candle lighting`() {
        // The Western Wall.
        val jerusalem = ZmanimPlaces.at(31.7767, 35.2345, israel)
        assertEquals(ZmanimPlaces.HERE, jerusalem.id)
        assertEquals("ירושלים", jerusalem.name)
        assertEquals(40, jerusalem.candleLightingMinutes)
        assertTrue(jerusalem.inIsrael)

        assertEquals(30, ZmanimPlaces.at(32.7940, 34.9896, israel).candleLightingMinutes, "Haifa")
        val bneiBrak = ZmanimPlaces.at(32.0807, 34.8338, israel)
        assertEquals("בני ברק", bneiBrak.name)
        assertEquals(18, bneiBrak.candleLightingMinutes)
    }

    @Test
    fun `the height is the city's, or that of the town around, and none abroad`() {
        assertEquals(ZmanimPlaces.JERUSALEM.elevation, ZmanimPlaces.at(31.7767, 35.2345, israel).elevation)
        val abuGhosh = ZmanimPlaces.at(31.8060, 35.1100, israel)
        assertEquals("אבו גוש", abuGhosh.name)
        assertEquals(707.0, abuGhosh.elevation)
        assertEquals(0.0, ZmanimPlaces.at(-26.2041, 28.0473, ZoneId.of("Africa/Johannesburg")).elevation)
        assertTrue(ZmanimPlaces.ALL.filterNot { it.inIsrael }.all { it.elevation == 0.0 })
    }

    @Test
    fun `the heights of the cities are those of the localities`() {
        val heights = Localities.all.groupBy { it.name }.mapValues { (_, places) -> places.maxBy { it.population } }
        // Jerusalem's is of the Temple Mount, and Tel Aviv is called "תל אביב-יפו" there.
        val cities = ZmanimPlaces.ALL.filter { it.inIsrael } - ZmanimPlaces.JERUSALEM
        for (city in cities) {
            val place = heights[city.name] ?: heights.getValue("${city.name}-יפו")
            assertEquals(place.elevation.toDouble(), city.elevation, city.name)
        }
    }

    @Test
    fun `abroad it follows the phone's zone and the diaspora calendar`() {
        val zone = ZoneId.of("America/New_York")
        val manhattan = ZmanimPlaces.at(40.7500, -73.9900, zone)
        assertEquals("ניו יורק", manhattan.name)
        assertFalse(manhattan.inIsrael)
        assertEquals(zone, manhattan.zone)
        // Far from every place on the list: no name, the times are still the position's.
        assertEquals("", ZmanimPlaces.at(64.1466, -21.9426, ZoneId.of("Atlantic/Reykjavik")).name)
    }

    @Test
    fun `candle lighting by position in Jerusalem is Jerusalem's`() = runTest {
        val friday = BuiltinContext(LocalDateTime.parse("2026-12-18T09:00"))
        val args = mapOf("which" to "candle_lighting")
        val here = ZmanimGet { ZmanimPlaces.at(31.7780, 35.2354, israel) }.invoke(args, friday)
        val city = ZmanimGet { ZmanimPlaces.JERUSALEM }.invoke(args, friday)
        assertEquals(city.data["time"], here.data["time"])
        assertEquals("ירושלים", here.data["city"])
    }
}
