package io.github.efrul.ozersheli.widgets

import android.content.Context
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.text.FontWeight
import androidx.test.core.app.ApplicationProvider
import io.github.efrul.ozersheli.widgets.config.WidgetShape
import io.github.efrul.ozersheli.widgets.hebrewdate.PageFit
import io.github.efrul.ozersheli.widgets.hebrewdate.PageLine
import io.github.efrul.ozersheli.widgets.note.note
import io.github.efrul.ozersheli.widgets.style.CellGrid
import io.github.efrul.ozersheli.widgets.style.TextRoom
import io.github.efrul.ozersheli.widgets.style.TileWords
import io.github.efrul.ozersheli.widgets.style.tiles
import io.github.efrul.ozersheli.widgets.suggest.SuggestionFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What fits in a widget of a given size, with text as the phone measures it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-xhdpi")
class WidgetFitTest {
    private val room = TextRoom(ApplicationProvider.getApplicationContext<Context>())
    private val actions = listOf("סדר היום", "טיימר ל-10 דקות", "לנווט הביתה", "להתקשר לאמא", "פתק", "תזכורת")

    private fun size(width: Int, height: Int) = DpSize(width.dp, height.dp)

    @Test
    fun aGridHasNoEmptyRow() {
        val choices = CellGrid.choices(5, size(200, 100), gap = 4.dp)
        assertTrue(choices.all { it.columns * (it.rows - 1) < 5 })
        assertEquals(5, choices.maxOf { it.columns })
        val row = choices.first { it.columns == 4 && it.rows == 1 }
        assertEquals(size(47, 100), row.cell)
    }

    @Test
    fun theGridWithTheMostThingsWinsAndThenTheRoomiest() {
        val grid = CellGrid.most(6, size(300, 200), gap = 0.dp) { it.cell.width >= 60.dp && it.cell.height >= 60.dp }
        assertNotNull(grid)
        assertEquals(3 to 2, grid!!.columns to grid.rows)
        assertNull(CellGrid.most(6, size(50, 50), gap = 0.dp) { it.cell.width >= 60.dp })
    }

    @Test
    fun aTileKeepsItsNameWhole() {
        val words = listOf(TileWords("פנס", "דולק"), TileWords("זמני היום"))
        listOf(size(70, 70), size(90, 90), size(180, 60), size(200, 200)).forEach { cell ->
            val fit = room.tiles(words, cell)
            assertTrue("$cell: $fit", fit.whole)
            words.forEach {
                assertTrue(
                    "$cell: $fit",
                    room.wordWidth(it.label, fit.text, FontWeight.Medium) <= cell.width,
                )
            }
        }
        assertTrue(room.tiles(words, size(200, 200)).text.value > room.tiles(words, size(70, 70)).text.value)
        assertTrue("beside in a low cell", room.tiles(words, size(180, 48)).beside)
    }

    @Test
    fun whereANameHasNoRoomTheIconStaysOrTheNameAsTheWidgetPrefers() {
        val words = listOf(TileWords("תזכורת"))
        val names = room.tiles(words, size(50, 26))
        assertNull(names.icon)
        assertEquals(2, names.lines)
        val icons = room.tiles(words, size(50, 26), iconFirst = true)
        assertNotNull(icons.icon)
        assertEquals(0, icons.lines)
    }

    @Test
    fun aNoteIsReadWholeInTheLargestTextThatFits() {
        val body = "4512, ואחר כך המפתח הקטן"
        val small = room.note("קוד לשער", body, size(130, 60))
        val large = room.note("קוד לשער", body, size(130, 200))
        assertTrue("${small.text} < ${large.text}", small.text.value < large.text.value)
        listOf(small to 60, large to 200).forEach { (fit, height) ->
            val title = room.line(fit.title, FontWeight.Bold) * fit.titleLines
            assertTrue(title + room.height(body, fit.text, width = 130.dp) <= height.dp)
        }
        // No word is broken for the sake of larger text.
        assertTrue(room.wordWidth("המעלית", room.note("", "ליד המעלית", size(60, 300)).text) <= 60.dp)
    }

    @Test
    fun aLongNoteHasAsManyLinesAsThereAre() {
        val fit = room.note("מתכון", "שורה של מתכון ארוך מאוד. ".repeat(60), size(130, 100))
        assertEquals(14.sp, fit.text)
        assertEquals(1, fit.titleLines)
        assertTrue(room.line(fit.title, FontWeight.Bold) + room.line(fit.text) * fit.bodyLines <= 100.dp)
        assertTrue(fit.bodyLines >= 3)
    }

    @Test
    fun theDateFillsItsShape() {
        val date = listOf(PageLine("ו׳", 38, strong = true), PageLine("טבת", 16, strong = true))
        val whole = date + PageLine("חצות היום 11:35", 12)
        fun of(side: Dp) = PageFit.of(listOf(whole to 1.2f, date to 0f), WidgetShape.CIRCLE, side, room)
        assertEquals("a small page is the date alone", date, of(80.dp).lines)
        assertEquals("a large one says more", whole, of(260.dp).lines)
        assertTrue(of(80.dp).scale < of(120.dp).scale)
        // The corners of a square are part of it.
        val square = PageFit.of(listOf(date to 0f), WidgetShape.ROUNDED, 120.dp, room)
        assertTrue(square.scale > of(120.dp).scale)
    }

    @Test
    fun suggestionsShowTheMostWholeNames() {
        val row = SuggestionFit.of(actions, size(372, 84), room)
        assertEquals(1, row.grid.rows)
        assertTrue("$row", row.grid.columns >= 4)
        val high = SuggestionFit.of(actions, size(170, 270), room)
        assertEquals(6, high.grid.cells)
        assertEquals(2, high.grid.columns)
        assertFalse("the circles grow with the widget", high.circle < row.circle)
        val one = SuggestionFit.of(actions, size(60, 80), room)
        assertEquals(1, one.grid.cells)
    }
}
