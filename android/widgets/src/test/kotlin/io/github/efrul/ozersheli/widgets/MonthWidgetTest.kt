package io.github.efrul.ozersheli.widgets

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.mutablePreferencesOf
import io.github.efrul.ozersheli.widgets.month.DayTexts
import io.github.efrul.ozersheli.widgets.month.ShownMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Which month "חודש" shows after its arrows, and how large its days are written. */
class MonthWidgetTest {
    private val wednesday = LocalDate.of(2026, 12, 16)

    @Test
    fun theArrowsAddUpAndTheNextDayIsBackOnThisMonth() {
        val state = mutablePreferencesOf()
        assertEquals(0, ShownMonth.offset(state, wednesday))
        ShownMonth.move(state, wednesday, 1)
        ShownMonth.move(state, wednesday, 1)
        assertEquals(2, ShownMonth.offset(state, wednesday))
        ShownMonth.move(state, wednesday, -1)
        assertEquals(1, ShownMonth.offset(state, wednesday))
        assertEquals(0, ShownMonth.offset(state, wednesday.plusDays(1)))
        ShownMonth.move(state, wednesday.plusDays(1), -1)
        assertEquals("from this month, not from yesterday's", -1, ShownMonth.offset(state, wednesday.plusDays(1)))
    }

    @Test
    fun aLowDayKeepsItsMainDate() {
        fun texts(height: Int, both: Boolean) = DayTexts(DpSize(50.dp, height.dp), both, widest = 1.7f)
        assertTrue(texts(38, both = true).showOther)
        assertFalse(texts(38, both = false).showOther)
        assertFalse(texts(20, both = true).showOther)
    }

    /** Four cells of a phone of 349dp, stretched down: "כ״א" was cut to "כ״". */
    @Test
    fun aHighAndNarrowDayHasAWholeDate() {
        val tile = DpSize(33.dp, 60.dp)
        val hebrew = DayTexts(tile, both = true, widest = 1.8f)
        assertTrue("${hebrew.main}", hebrew.main * 1.8f < tile.width)
        assertTrue("digits have room to be larger", DayTexts(tile, both = true, widest = 1.1f).main > hebrew.main)
    }
}
