package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The zmanim as the recognizer asks for them: those that `zmanim.get` answers with. */
class PlaceZmanimTest {
    private val zmanim = PlaceZmanim(ZmanimPlaces.JERUSALEM)
    private val now = LocalDateTime.of(2026, 12, 16, 10, 0) // Wednesday, 6 Tevet

    @Test
    fun `every zman of zmanim get is known, at the same time`() = runTest {
        val get = ZmanimGet { ZmanimPlaces.JERUSALEM }
        // Shabbat has havdalah, its eve candle lighting, and 10 Tevet is a fast: 20.12.2026.
        val dates = mapOf(
            Zman.CANDLE_LIGHTING to LocalDate.of(2026, 12, 18),
            Zman.HAVDALAH to LocalDate.of(2026, 12, 19),
            Zman.FAST_START to LocalDate.of(2026, 12, 20),
            Zman.FAST_END to LocalDate.of(2026, 12, 20),
        )
        for (zman in Zman.entries) {
            val date = dates[zman] ?: LocalDate.of(2026, 12, 17)
            val answer = get.invoke(mapOf("which" to zman.id, "date" to date.toString()), BuiltinContext(now)).data
            val at = zmanim.at(zman.id, date, null)
            assertEquals(answer["time"], at?.toLocalTime()?.toString(), zman.id)
            if (zman.twoOpinions) {
                assertEquals(
                    answer["gra"],
                    zmanim.at(zman.id, date, "gra")?.toLocalTime()?.toString(),
                )
            }
        }
        assertNull(zmanim.at("candle_lighting", LocalDate.of(2026, 12, 17), null), "a Thursday")
        assertNull(zmanim.at("no_such_zman", LocalDate.of(2026, 12, 17), null))
    }

    @Test
    fun `every zman is read by its Hebrew name`() {
        val said = mapOf(
            Zman.HAVDALAH to "אחרי צאת השבת",
            Zman.MISHEYAKIR to "בזמן משיכיר",
        )
        for (zman in Zman.entries) {
            val text = said[zman] ?: "עשר דקות אחרי ${zman.label}"
            val at = ZmanTimes.parse(text, now, zmanim)
            val offset = if (zman in said) 0L else 10L
            val dates = generateSequence(now.toLocalDate()) { it.plusDays(1) }.take(60)
            val expected = dates.firstNotNullOf { day ->
                zmanim.at(zman.id, day, null)?.plusMinutes(offset)?.takeIf {
                    it >
                        now
                }
            }
            assertEquals(expected, at, text)
        }
    }

    @Test
    fun `the times are on the clock of the phone`() {
        // Sunset in Jerusalem, for a phone in London: two hours less.
        val there = PlaceZmanim(ZmanimPlaces.JERUSALEM, ZoneId.of("Europe/London"))
        val date = LocalDate.of(2026, 12, 17)
        assertEquals(zmanim.at("sunset", date, null)!!.minusHours(2), there.at("sunset", date, null))
    }
}
