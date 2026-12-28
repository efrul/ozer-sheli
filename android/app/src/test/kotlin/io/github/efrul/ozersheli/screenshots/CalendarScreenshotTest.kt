package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.ui.calendar.CalendarActions
import io.github.efrul.ozersheli.ui.calendar.CalendarModel
import io.github.efrul.ozersheli.ui.calendar.CalendarScreen
import io.github.efrul.ozersheli.ui.calendar.CalendarView
import io.github.efrul.ozersheli.ui.calendar.DatePanel
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.DayMark
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import io.github.efrul.ozersheli.ui.calendar.EventContext
import io.github.efrul.ozersheli.ui.calendar.EventDraft
import io.github.efrul.ozersheli.ui.calendar.EventScreen
import io.github.efrul.ozersheli.ui.calendar.MonthBasis
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

/**
 * The calendar (docs/design/screens.md §14, sketches `cal-month`, `cal-add` and `cal-add-2`) on the mini phone, on
 * Sunday 20.12.2026 as in the sketch: December by the Gregorian month, Tevet by the Hebrew one, and a new event by a
 * Hebrew date after sunset, with the question asked on a date in Adar.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class CalendarScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 20)
    private val dates = HebrewDates()

    private val marks: (LocalDate) -> List<DayMark> = { day ->
        when (day.dayOfMonth) {
            today.dayOfMonth -> listOf(DayMark.HEBREW, DayMark.EVENT)
            16 -> listOf(DayMark.EVENT, DayMark.EVENT, DayMark.EVENT)
            18, 22, 29 -> listOf(DayMark.EVENT)
            else -> emptyList()
        }
    }

    private val entries = listOf(
        DayEntry("ארוחה אצל סבתא", EntrySource.OURS, time = LocalTime.of(18, 0), repeat = "NONE", id = 1),
        DayEntry("יום ההולדת של נגה", EntrySource.OURS, repeat = "HEBREW_YEARLY", id = 2),
        DayEntry("ישיבת צוות", EntrySource.DEVICE, time = LocalTime.of(9, 30), until = LocalTime.of(10, 15), id = 3),
    )

    private fun view(basis: MonthBasis, shown: CalendarDates = CalendarDates.BOTH, day: LocalDate = today) =
        CalendarView(
            month = CalendarModel.month(basis, day, dates, marks),
            selected = day,
            today = today,
            entries = { if (it == today) CalendarModel.sorted(entries) else emptyList() },
            shown = shown,
        )

    @Test
    fun gregorian() = compose.capture("calendar") { Month(MonthBasis.GREGORIAN) }

    @Test
    fun hebrew() = compose.capture("calendar_hebrew") { Month(MonthBasis.HEBREW) }

    /** A month over six weeks, the highest there is: the line of the selected day is still over the "+". */
    @Test
    fun sixWeeks() = compose.capture("calendar_six_weeks") {
        Month(MonthBasis.HEBREW, LocalDate.of(2027, 1, 9))
    }

    /** The longer name of a month in a leap year, between the arrows, with text of 200%. */
    @Test
    fun leapAdar() = compose.capture("calendar_leap_adar_large", fontScale = 2f) {
        Month(MonthBasis.HEBREW, LocalDate.of(2027, 2, 21))
    }

    /** Only the dates of one calendar, as chosen in the settings: the days have one number, and a larger one. */
    @Test
    fun hebrewOnly() = compose.capture("calendar_hebrew_only") {
        CalendarScreen(view = view(MonthBasis.HEBREW, CalendarDates.HEBREW), actions = NoActions(), onBack = {})
    }

    /** The choice of a date that every screen has: by the Hebrew calendar first, and by a day, a month and a year too. */
    @Test
    fun date() {
        val chosen = mutableListOf<LocalDate>()
        compose.setThemed {
            DatePanel(start = today, today = today, onDate = { chosen += it }, onDismiss = {}, earliest = today)
        }
        compose.captureScreen("calendar_date")
        compose.onNodeWithText("לועזי").performClick()
        compose.onNodeWithText("דצמבר 2026").performClick()
        compose.captureScreen("calendar_date_parts")
        compose.onNodeWithText("אישור").performClick()
        assertEquals(listOf(today), chosen)
    }

    @Test
    fun list() {
        compose.setThemed { Month(MonthBasis.GREGORIAN) }
        val down = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        compose.onNode(hasScrollToNodeAction() and down).performScrollToNode(hasText("ארוחה אצל סבתא"))
        compose.captureScreen("calendar_day")
    }

    /** The title opens the choice of a month, and the other calendar's months are one tap away. */
    @Test
    fun pick() {
        val chosen = mutableListOf<LocalDate>()
        val actions = object : NoActions() {
            override fun select(date: LocalDate) {
                chosen += date
            }
        }
        compose.setThemed { CalendarScreen(view = view(MonthBasis.HEBREW), actions = actions, onBack = {}) }
        compose.onNodeWithText("טבת תשפ״ז").performClick()
        compose.captureScreen("calendar_pick")
        compose.onNodeWithText("ניסן").performClick()
        assertEquals("ניסן תשפ״ז", CalendarModel.month(MonthBasis.HEBREW, chosen.single(), dates).title)
    }

    @Test
    fun zmanim() {
        var opened = 0
        val actions = object : NoActions() {
            override fun zmanim() {
                opened++
            }
        }
        compose.setThemed { CalendarScreen(view = view(MonthBasis.GREGORIAN), actions = actions, onBack = {}) }
        compose.onNodeWithContentDescription("זמני היום").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun newEvent() = compose.capture("calendar_add") {
        Event(
            EventDraft(
                title = "חתונה של רוני",
                hebrew = true,
                date = LocalDate.of(2027, 1, 5),
                start = LocalTime.of(19, 0),
                end = LocalTime.of(23, 30),
                repeat = "NONE",
                alerts = listOf(1440, 60),
            ),
        )
    }

    /** An event that is there has "מחיקה" too, beside the title and "שמירה". */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE_ZOOMED)
    fun editEvent() = compose.capture("calendar_edit") {
        Event(
            EventDraft(id = 1, title = "חתונה של רוני", date = LocalDate.of(2027, 1, 5), start = LocalTime.of(19, 0)),
            onDelete = {},
        )
    }

    /** The end of the editor: when to alert and how, one more alert, the place and the note. */
    @Test
    fun eventAlerts() {
        var draft by mutableStateOf(
            EventDraft(title = "חתונה של רוני", date = LocalDate.of(2027, 1, 5), alerts = listOf(30)),
        )
        compose.setThemed {
            EventScreen(
                draft = draft,
                context = EventContext(today = today, sunset = DayZmanim.sunset(draft.date), dates = dates),
                onChange = { draft = it },
                onSave = {},
                onDelete = null,
                onClose = {},
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("הערה"))
        compose.onNodeWithText("עוד התראה").performClick()
        compose.onNodeWithText("יום לפני").performClick()
        assertEquals(listOf(1440, 30), draft.alerts)
        compose.onNodeWithText("כמו בהגדרות: עם צליל").performClick()
        compose.captureScreen("calendar_add_alert_style")
        compose.onNodeWithText("בצלצול").performClick()
        assertEquals(AlertStyle.RING, draft.alertStyle)
        compose.captureScreen("calendar_add_alerts")
        // One that is there opens to change it or take it away.
        compose.onNodeWithText("יום לפני").performClick()
        compose.onNodeWithText("בלי התראה").performClick()
        assertEquals(listOf(30), draft.alerts)
    }

    @Test
    fun adarQuestion() {
        // י״ד באדר תשפ״ח, a common year: a yearly event asks where it falls in a leap year.
        val draft =
            EventDraft(
                title = "פורים",
                hebrew = true,
                date = LocalDate.of(2028, 3, 12),
                allDay = true,
                repeat = "HEBREW_YEARLY",
            )
        compose.setThemed { Event(draft) }
        compose.onNodeWithText("שמירה").performClick()
        compose.captureScreen("calendar_add_adar")
    }

    @Composable
    private fun Month(basis: MonthBasis, day: LocalDate = today) =
        CalendarScreen(view = view(basis, day = day), actions = NoActions(), onBack = {})

    @Composable
    private fun Event(draft: EventDraft, onDelete: (() -> Unit)? = null) = EventScreen(
        draft = draft,
        context = EventContext(today = today, sunset = DayZmanim.sunset(draft.date), dates = dates),
        onChange = {},
        onSave = {},
        onDelete = onDelete,
        onClose = {},
    )

    private open class NoActions : CalendarActions {
        override fun move(months: Int) = Unit

        override fun today() = Unit

        override fun basis(basis: MonthBasis) = Unit

        override fun select(date: LocalDate) = Unit

        override fun add() = Unit

        override fun open(entry: DayEntry) = Unit

        override fun zmanim() = Unit

        override fun settings() = Unit
    }
}
