package io.github.efrul.ozersheli.widgets

import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.widgets.zmanim.ZmanRoom
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How "זמני היום" sets out its zmanim in the room it is given. */
class ZmanimPlanTest {
    /** About what the names and the times take: a name of nine letters, "00:00", and a line. */
    private fun room(text: Int) = ZmanRoom(name = (text * 4.6f).dp, time = (text * 2.8f).dp, line = (text * 1.2f).dp)

    private fun plan(width: Int, height: Int, count: Int = 10) = ZmanimPlan.of(count, width.dp, height.dp, ::room)

    @Test
    fun allOfThemAreInOneColumnWhereItIsHighAndInTwoWhereItIsWide() {
        val high = plan(width = 190, height = 300)
        assertEquals(1, high.columns)
        assertEquals(10, high.rows)
        val wide = plan(width = 370, height = 150)
        assertEquals(2, wide.columns)
        assertEquals(5, wide.rows)
    }

    @Test
    fun aLargerWidgetHasLargerText() {
        val small = plan(width = 370, height = 150)
        val large = plan(width = 370, height = 380)
        assertEquals(10, large.cells)
        assertTrue("${small.text} < ${large.text}", small.text < large.text)
    }

    @Test
    fun whereNotAllFitThereAreAsManyAsHaveAWholeLine() {
        val plan = plan(width = 160, height = 100)
        assertEquals(1, plan.columns)
        assertEquals(4, plan.rows)
        assertEquals(false, plan.stacked)
    }

    @Test
    fun theTimeIsUnderTheNameOnlyWhereItHasNoRoomBesideIt() {
        assertEquals(false, plan(width = 130, height = 120).stacked)
        val narrow = plan(width = 90, height = 120)
        assertEquals(true, narrow.stacked)
        assertEquals(3, narrow.rows)
    }

    @Test
    fun thereIsAlwaysOne() {
        assertEquals(ZmanimPlan(columns = 1, rows = 1, stacked = true, text = 12), plan(width = 40, height = 20))
    }
}
