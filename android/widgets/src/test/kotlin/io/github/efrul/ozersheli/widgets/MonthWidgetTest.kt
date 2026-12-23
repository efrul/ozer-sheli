package io.github.efrul.ozersheli.widgets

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
        assertTrue(DayTexts(tile = 38.dp, both = true).showOther)
        assertFalse(DayTexts(tile = 38.dp, both = false).showOther)
        assertFalse(DayTexts(tile = 20.dp, both = true).showOther)
    }
}
