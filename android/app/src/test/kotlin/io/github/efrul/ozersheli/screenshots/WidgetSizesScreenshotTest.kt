package io.github.efrul.ozersheli.screenshots

import androidx.glance.appwidget.GlanceAppWidget
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.widgets.actions.MyActionsWidget
import io.github.efrul.ozersheli.widgets.capture.QuickCaptureWidget
import io.github.efrul.ozersheli.widgets.commandbar.CommandBarWidget
import io.github.efrul.ozersheli.widgets.config.WidgetContact
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDateWidget
import io.github.efrul.ozersheli.widgets.list.ListWidget
import io.github.efrul.ozersheli.widgets.listen.DialWidget
import io.github.efrul.ozersheli.widgets.listen.DictateWidget
import io.github.efrul.ozersheli.widgets.listen.SongWidget
import io.github.efrul.ozersheli.widgets.month.MonthWidget
import io.github.efrul.ozersheli.widgets.nextup.NextUpWidget
import io.github.efrul.ozersheli.widgets.note.NoteWidget
import io.github.efrul.ozersheli.widgets.note.NotesWidget
import io.github.efrul.ozersheli.widgets.suggest.SuggestionsWidget
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimWidget
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every widget at the sizes a home screen lets it be stretched to, on a phone of four columns and, with large text, on
 * the mini phone's five (docs/design/widgets.md, "גדלים"): each one uses the room it was given.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = PHONE_SHEET, application = WidgetShotsApp::class)
class WidgetSizesScreenshotTest {
    @get:Rule
    val device = ShotDevice()

    @Before
    fun seed() = WidgetShots.seed(ApplicationProvider.getApplicationContext<WidgetShotsApp>().graph)

    @Test
    fun zmanim() = sizes("zmanim", ZmanimWidget(), WIDE)

    @Test
    fun nextUp() = sizes("next_up", NextUpWidget(), WIDE)

    @Test
    fun hebrewDate() = sizes("hebrew_date", HebrewDateWidget(), WIDE)

    @Test
    fun note() = sizes("note", NoteWidget(), WIDE)

    @Test
    fun notes() = sizes("notes", NotesWidget(), HIGH)

    @Test
    fun list() = sizes("list", ListWidget(), HIGH)

    @Test
    fun suggestions() = sizes("suggestions", SuggestionsWidget(), WIDE)

    @Test
    fun myActions() = sizes("my_actions", MyActionsWidget(), ALL)

    @Test
    fun quickCapture() = sizes("quick_capture", QuickCaptureWidget(), ALL)

    @Test
    fun dictate() = sizes("dictate", DictateWidget(), SMALL)

    @Test
    fun dial() = sizes(
        "dial",
        DialWidget(),
        ALL,
        WidgetSettings(
            contacts = listOf("אמא", "נועה", "יוסי", "סבתא", "דני").mapIndexed { i, name ->
                WidgetContact(name, "05000000$i")
            },
        ),
    )

    @Test
    fun month() = sizes("month", MonthWidget(), if (Shots.onMiniPhone) MONTH else listOf(listOf(3 to 2)) + MONTH)

    @Test
    fun commandBar() = sizes("command_bar", CommandBarWidget(), ROW)

    @Test
    fun song() = sizes("song", SongWidget(), ROW)

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneZmanim() = zmanim()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneNextUp() = nextUp()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneHebrewDate() = hebrewDate()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneNote() = note()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneNotes() = notes()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneList() = list()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneSuggestions() = suggestions()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneMyActions() = myActions()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneQuickCapture() = quickCapture()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneDictate() = dictate()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneDial() = dial()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneMonth() = month()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneCommandBar() = commandBar()

    @Test
    @Config(qualifiers = MINI_PHONE_SHEET)
    fun miniPhoneSong() = song()

    /** [widget] at each of [rows]' sizes, in columns and rows of the test's home screen. */
    private fun sizes(
        name: String,
        widget: GlanceAppWidget,
        rows: List<List<Pair<Int, Int>>>,
        settings: WidgetSettings = WidgetSettings(),
    ) {
        val (column, row) = if (Shots.onMiniPhone) 68 to 102 else 96 to 108
        val cells = rows.map { line ->
            line.map { (columns, high) -> cell(widget, columns * column - 11, high * row - 13, settings = settings) }
        }
        board("widget_sizes_$name", *cells.toTypedArray())
    }

    private companion object {
        val ROW = listOf(listOf(3 to 1), listOf(4 to 1))
        val MONTH = listOf(listOf(4 to 2), listOf(4 to 3), listOf(4 to 4))
        val SMALL = listOf(listOf(1 to 1, 2 to 1), listOf(1 to 2, 2 to 2))
        val HIGH = listOf(
            listOf(2 to 2, 2 to 3),
            listOf(3 to 2),
            listOf(4 to 2),
            listOf(3 to 3),
            listOf(4 to 3),
            listOf(4 to 4),
        )
        val WIDE = listOf(listOf(2 to 1), listOf(3 to 1), listOf(4 to 1)) + HIGH
        val ALL = listOf(listOf(1 to 1, 2 to 1), listOf(1 to 2)) + WIDE.drop(1)
    }
}

/** [Shots.PHONE] and [Shots.MINI_PHONE], high enough for a sheet of widgets. */
private const val PHONE_SHEET = "he-rIL-ldrtl-w411dp-h2800dp-xhdpi"
private const val MINI_PHONE_SHEET = "he-rIL-ldrtl-w349dp-h2800dp-220dpi"
