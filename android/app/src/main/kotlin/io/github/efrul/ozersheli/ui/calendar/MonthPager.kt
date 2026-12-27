package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.flow.drop
import java.time.LocalDate
import kotlin.math.abs

/**
 * The months, the weeks or the days of a calendar side by side, which turn with the finger. The calendar says which one
 * it is on ([page]), and another one is shown at once when that changes; one that the finger stopped on is [onPage].
 * Another [kind] of pages has a place of its own.
 */
@Composable
internal fun rememberPages(kind: Any?, page: Int, onPage: (Int) -> Unit): PagerState = key(kind) {
    val pages = rememberPagerState(page) { PAGES }
    val current by rememberUpdatedState(page)
    val turn by rememberUpdatedState(onPage)
    LaunchedEffect(pages, page) { if (pages.settledPage != page) pages.scrollToPage(page) }
    LaunchedEffect(pages) {
        snapshotFlow { pages.settledPage }.drop(1).collect { if (it != current) turn(it) }
    }
    pages
}

/**
 * The months of [pages] ([CalendarModel.page]), each drawn by [grid]. Between a month of five weeks and one of six the
 * height goes with the finger too, and what is under the month does not jump. Without [turns] it stays on its month.
 * Pages of another kind are another pager: the places of one calendar's months say nothing in the other.
 */
@Composable
internal fun MonthPager(
    pages: PagerState,
    month: (page: Int) -> CalendarMonth,
    size: GridSize,
    modifier: Modifier = Modifier,
    turns: Boolean = true,
    grid: @Composable (CalendarMonth) -> Unit,
) = key(pages) {
    val at by rememberUpdatedState(month)
    HorizontalPager(
        state = pages,
        userScrollEnabled = turns,
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val pager = measurable.measure(constraints.copy(minHeight = 0))
                val turned = pages.currentPageOffsetFraction
                val height = if (turned == 0f) {
                    pager.height
                } else {
                    fun of(page: Int) = WEEKDAYS_HEIGHT + size.week * at(page).weeks.size
                    val next = pages.currentPage + if (turned > 0) 1 else -1
                    minOf(pager.height, lerp(of(pages.currentPage), of(next), abs(turned)).roundToPx())
                }
                layout(pager.width, height) { pager.place(0, 0) }
            },
    ) { page -> grid(remember(page, month) { month(page) }) }
}

/** The page of the week that [date] is in, from its Sunday. */
internal fun weekPage(date: LocalDate): Int = Math.floorDiv(date.toEpochDay() + THURSDAY, WEEK).toInt() + HALF

/** The Sunday of the week on [page]. */
internal fun weekAt(page: Int): LocalDate = LocalDate.ofEpochDay((page - HALF) * WEEK - THURSDAY)

/** The page of [date] among the days. */
internal fun dayPage(date: LocalDate): Int = date.toEpochDay().toInt() + HALF

/** The day on [page]. */
internal fun dayAt(page: Int): LocalDate = LocalDate.ofEpochDay((page - HALF).toLong())

/** More than anyone turns through, before 1970 and after it. */
private const val PAGES = 2_000_000
private const val HALF = PAGES / 2
private const val WEEK = 7L

/** 1.1.1970, from which days are counted, was one: so many days after its Sunday. */
private const val THURSDAY = 4L
