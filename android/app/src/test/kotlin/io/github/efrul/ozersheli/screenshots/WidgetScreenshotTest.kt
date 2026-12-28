package io.github.efrul.ozersheli.screenshots

import android.app.AlarmManager
import android.app.AlarmManager.AlarmClockInfo
import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.BackgroundWork
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.widgets.WidgetDependencies
import io.github.efrul.ozersheli.widgets.WidgetDependenciesProvider
import io.github.efrul.ozersheli.widgets.actions.MyActionsWidget
import io.github.efrul.ozersheli.widgets.capture.QuickCaptureWidget
import io.github.efrul.ozersheli.widgets.commandbar.CommandBarWidget
import io.github.efrul.ozersheli.widgets.config.CaptureAction
import io.github.efrul.ozersheli.widgets.config.ContentChoices
import io.github.efrul.ozersheli.widgets.config.NotesSource
import io.github.efrul.ozersheli.widgets.config.WidgetConfigScreen
import io.github.efrul.ozersheli.widgets.config.WidgetContact
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetShape
import io.github.efrul.ozersheli.widgets.config.WidgetStyle
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDateWidget
import io.github.efrul.ozersheli.widgets.list.ListWidget
import io.github.efrul.ozersheli.widgets.listen.DialWidget
import io.github.efrul.ozersheli.widgets.listen.DictateWidget
import io.github.efrul.ozersheli.widgets.listen.SongWidget
import io.github.efrul.ozersheli.widgets.minyan.MinyanimWidget
import io.github.efrul.ozersheli.widgets.month.MonthWidget
import io.github.efrul.ozersheli.widgets.nextup.NextUpWidget
import io.github.efrul.ozersheli.widgets.note.NoteWidget
import io.github.efrul.ozersheli.widgets.note.NotesWidget
import io.github.efrul.ozersheli.widgets.suggest.SuggestionsWidget
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimWidget
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import io.github.efrul.ozersheli.widgets.R as WidgetR

/**
 * An application whose widgets read an in-memory database with fixed data and a fixed clock. A test may move [clock]
 * before it draws, to show another moment (the Hebrew date widget on Friday and on Shabbat).
 */
class WidgetShotsApp :
    Application(),
    BackgroundWork,
    WidgetDependenciesProvider {
    var clock: Clock = WidgetShots.clock

    override val work: Job = SupervisorJob()

    private var built: AppGraph? = null

    val graph: AppGraph
        @Synchronized
        get() = built ?: object : AppGraph(this, WidgetShots.clock, OzerDatabase::inMemory) {
            override val clock: Clock get() = this@WidgetShotsApp.clock
            override val calendar: CalendarSource = WidgetShots.calendar

            override fun switchStates(): Flow<Map<Switch, SwitchState>> = flowOf(WidgetShots.switches)
        }.also { built = it }

    override val widgetDependencies: WidgetDependencies get() = graph

    /** Glance keeps the application of every widget that was drawn, and it must not keep the graph too. */
    override fun onTerminate() {
        work.cancel()
        built = null
        super.onTerminate()
    }
}

internal object WidgetShots {
    val zone: ZoneId = ZoneId.of("Asia/Jerusalem")

    /** Wednesday 16 December 2026, 08:30, as in the sketches. */
    val clock: Clock = clockAt(LocalDateTime.of(2026, 12, 16, 8, 30))

    fun clockAt(now: LocalDateTime): Clock = Clock.fixed(now.atZone(zone).toInstant(), zone)

    /** The switches of the sketch `widgets-act`: the torch on, Bluetooth off; Wi-Fi on, and switched in its settings. */
    val switches = mapOf(
        Switch.TORCH to SwitchState(on = true),
        Switch.BLUETOOTH to SwitchState(on = false),
        Switch.WIFI to SwitchState(on = true, opensSettings = true),
    )

    /** The kind of month the calendar was last left in ("GREGORIAN", "HEBREW"), which the month widget follows. */
    fun monthBasis(app: Application, basis: String) {
        app.getSharedPreferences("calendar", Context.MODE_PRIVATE).edit().putString("month_basis", basis).commit()
    }

    /** The calendar of the sketches' Wednesday: a team meeting at 11:00. */
    val calendar = object : CalendarSource {
        private val meeting = LocalDateTime.of(2026, 12, 16, 11, 0).let { start ->
            CalendarEntry(
                title = "ישיבת צוות",
                start = start,
                end = start.plusHours(1),
                eventId = 1,
                beginMillis = start.atZone(zone).toInstant().toEpochMilli(),
                endMillis = start.plusHours(1).atZone(zone).toInstant().toEpochMilli(),
            )
        }

        override fun canRead() = true

        override suspend fun events(day: LocalDate) = if (day ==
            meeting.start.toLocalDate()
        ) {
            listOf(meeting)
        } else {
            listOf()
        }
    }

    /** Two synagogues, for the widget of the minyanim. */
    fun minyanim(graph: AppGraph) = runBlocking {
        graph.minyanim.save(
            Shul(name = "אוהל משה", createdAt = 0, updatedAt = 0),
            listOf(
                Minyan(shulId = 0, prayer = "shacharit", minute = 390),
                Minyan(shulId = 0, prayer = "mincha", minute = 795),
                Minyan(shulId = 0, prayer = "arvit", zman = "tzeit", offset = 10),
            ),
        )
        graph.minyanim.save(
            Shul(name = "המניין המרכזי", createdAt = 0, updatedAt = 0),
            listOf(Minyan(shulId = 0, prayer = "mincha", zman = "sunset", offset = -20)),
        )
    }

    /**
     * The data of the sketches: a pinned shopping list with one item in the cart, the screens' notes and reminders,
     * the requests of the last weeks (for the suggested actions), and an alarm for tomorrow at 06:30 in the clock app.
     */
    fun seed(graph: AppGraph) = runBlocking {
        val lists = graph.lists
        // They have ids of their own, and the lists get the next ones.
        SampleData.notes.forEach { graph.notes.restore(it) }
        val shopping = lists.createList("קניות")
        val items = lists.addItems(shopping.id, listOf("חלב 3%", "לחם אחיד פרוס", "עגבניות", "ביצים L", "גבינה לבנה"))
        lists.setDone(items[3].id, true)
        lists.setPinned(shopping.id, true)
        lists.createList("מטלות")
        SampleData.reminders.forEach { graph.reminders.restore(it) }
        SampleData.history.forEach { graph.database.history().insert(it) }
        val alarm = ZonedDateTime.of(2026, 12, 17, 6, 30, 0, 0, zone).toInstant().toEpochMilli()
        val show = PendingIntent.getActivity(graph.context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        graph.context.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmClockInfo(alarm, show), show)
    }
}

/**
 * The widgets as the launcher shows them: Glance composes each one into RemoteViews (`GlanceAppWidget.compose`),
 * they are applied on a wallpaper-like background and captured with Roborazzi (docs/design/widgets.md).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = WidgetShotsApp::class)
class WidgetScreenshotTest {
    @get:Rule
    val device = ShotDevice()

    private val app: WidgetShotsApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun seed() = WidgetShots.seed(app.graph)

    @Test
    fun commandBar() = board(
        "widget_command_bar",
        listOf(cell(CommandBarWidget(), 380, 72)),
        listOf(cell(CommandBarWidget(), 380, 72, WidgetStyle.VIVID)),
        listOf(cell(CommandBarWidget(), 380, 72, WidgetStyle.OUTLINE)),
        listOf(
            cell(CommandBarWidget(), 200, 72, WidgetStyle.TONAL),
            cell(CommandBarWidget(), 168, 72, WidgetStyle.TRANSPARENT),
        ),
    )

    @Test
    fun list() = board(
        "widget_list",
        listOf(cell(ListWidget(), 380, 230)),
        listOf(cell(ListWidget(), 184, 200, WidgetStyle.TONAL), cell(ListWidget(), 184, 200, WidgetStyle.VIVID)),
    )

    @Test
    fun listDark() {
        RuntimeEnvironment.setQualifiers("+night")
        board(
            "widget_list_dark",
            listOf(cell(ListWidget(), 380, 230)),
            listOf(
                cell(ListWidget(), 184, 200, WidgetStyle.TRANSPARENT),
                cell(ListWidget(), 184, 200, WidgetStyle.APP),
            ),
        )
    }

    /** 1×1 in each shape and action, 2×1, the 2×2 grid and the tall column of pills. */
    @Test
    fun quickCapture() = board(
        "widget_quick_capture",
        listOf(
            cell(QuickCaptureWidget(), 84, 84),
            cell(
                QuickCaptureWidget(),
                84,
                84,
                settings = capture(WidgetStyle.TONAL, WidgetShape.CIRCLE, CaptureAction.VOICE),
            ),
            cell(
                QuickCaptureWidget(),
                84,
                84,
                settings = capture(WidgetStyle.VIVID, WidgetShape.ARCH, CaptureAction.NOTE),
            ),
            cell(
                QuickCaptureWidget(),
                84,
                84,
                settings = capture(WidgetStyle.OUTLINE, WidgetShape.ROUNDED, CaptureAction.REMINDER),
            ),
        ),
        listOf(cell(QuickCaptureWidget(), 184, 90), cell(QuickCaptureWidget(), 184, 90, WidgetStyle.TONAL)),
        listOf(cell(QuickCaptureWidget(), 184, 170), cell(QuickCaptureWidget(), 184, 230, WidgetStyle.VIVID)),
    )

    /** The pinned note in its color, a chosen note, other styles, and two notes at 4×2. */
    @Test
    fun note() = board(
        "widget_note",
        listOf(cell(NoteWidget(), 184, 184), cell(NoteWidget(), 184, 184, WidgetStyle.TRANSPARENT)),
        listOf(
            cell(NoteWidget(), 184, 84, settings = WidgetSettings(noteId = 5)),
            cell(NoteWidget(), 184, 84, WidgetStyle.OUTLINE),
        ),
        listOf(cell(NoteWidget(), 380, 170)),
    )

    /** The notes grid: pinned first (one is), and by the last edit at 4×4 in the tonal style. */
    @Test
    fun notesGrid() = board(
        "widget_notes",
        listOf(cell(NotesWidget(), 380, 170)),
        listOf(
            cell(
                NotesWidget(),
                380,
                360,
                settings = WidgetSettings(WidgetStyle.TONAL, notesSource = NotesSource.RECENT),
            ),
        ),
    )

    /** Reminders and tomorrow's alarm at 4×2, the first one at 4×1 and 2×1. */
    @Test
    fun nextUp() = board(
        "widget_next_up",
        listOf(cell(NextUpWidget(), 380, 240)),
        listOf(cell(NextUpWidget(), 380, 84, WidgetStyle.TONAL)),
        listOf(cell(NextUpWidget(), 184, 100, WidgetStyle.OUTLINE), cell(NextUpWidget(), 184, 100, WidgetStyle.VIVID)),
    )

    /**
     * The Hebrew date on Wednesday morning, with the parsha and the day's next zman (Jerusalem): 4×1, 2×1 and 2×2 in two
     * shapes.
     */
    @Test
    fun hebrewDate() = board(
        "widget_hebrew_date",
        listOf(cell(HebrewDateWidget(), 380, 84)),
        listOf(
            cell(HebrewDateWidget(), 184, 84, WidgetStyle.TONAL),
            cell(HebrewDateWidget(), 184, 84, WidgetStyle.OUTLINE),
        ),
        listOf(
            cell(HebrewDateWidget(), 184, 184, WidgetStyle.VIVID),
            cell(HebrewDateWidget(), 184, 184, settings = WidgetSettings(shape = WidgetShape.COOKIE)),
        ),
    )

    /** Candle lighting on Friday morning, and the end of Shabbat on Saturday afternoon (Jerusalem). */
    @Test
    fun hebrewDateWithZmanim() {
        app.clock = WidgetShots.clockAt(LocalDateTime.of(2026, 12, 18, 9, 0))
        board(
            "widget_hebrew_date_zmanim",
            listOf(cell(HebrewDateWidget(), 380, 84)),
            listOf(cell(HebrewDateWidget(), 184, 84, WidgetStyle.TONAL), cell(HebrewDateWidget(), 184, 184)),
        )
        app.clock = WidgetShots.clockAt(LocalDateTime.of(2026, 12, 19, 13, 0))
        board(
            "widget_hebrew_date_shabbat",
            listOf(cell(HebrewDateWidget(), 380, 84, WidgetStyle.VIVID)),
        )
    }

    /**
     * Wednesday at 20:00, after sunset: the Hebrew date is already the next day's, and the weekday says it is the
     * evening (4×1, 2×1 and 2×2).
     */
    @Test
    fun hebrewDateEvening() {
        app.clock = WidgetShots.clockAt(LocalDateTime.of(2026, 12, 16, 20, 0))
        board(
            "widget_hebrew_date_evening",
            listOf(cell(HebrewDateWidget(), 380, 84)),
            listOf(cell(HebrewDateWidget(), 184, 84, WidgetStyle.TONAL), cell(HebrewDateWidget(), 184, 184)),
        )
    }

    /**
     * The dashboard's ranking at 08:30 (the habits of the last weeks, the morning, the 09:00 reminder): 4×1 in four
     * styles, and eight actions at 4×2.
     */
    @Test
    fun suggestions() = board(
        "widget_suggestions",
        listOf(cell(SuggestionsWidget(), 380, 96)),
        listOf(cell(SuggestionsWidget(), 380, 180, WidgetStyle.TONAL)),
        listOf(cell(SuggestionsWidget(), 380, 96, WidgetStyle.VIVID)),
        listOf(cell(SuggestionsWidget(), 380, 96, WidgetStyle.TRANSPARENT)),
        listOf(cell(SuggestionsWidget(), 380, 96, WidgetStyle.OUTLINE)),
    )

    /** The new widgets in dark mode, in the system and app styles. */
    @Test
    fun catalogDark() {
        RuntimeEnvironment.setQualifiers("+night")
        board(
            "widget_catalog_dark",
            listOf(cell(NextUpWidget(), 380, 240)),
            listOf(cell(NoteWidget(), 184, 184), cell(HebrewDateWidget(), 184, 184, WidgetStyle.APP)),
            listOf(cell(QuickCaptureWidget(), 184, 90), cell(NextUpWidget(), 184, 90, WidgetStyle.APP)),
            listOf(cell(SuggestionsWidget(), 380, 96)),
        )
    }

    /** "הפעולות שלי": 1×1 in a few shapes and states, 2×2 as in the sketch, and 4×2, in the five styles. */
    @Test
    fun myActions() = board(
        "widget_my_actions",
        listOf(
            cell(MyActionsWidget(), 84, 84),
            cell(MyActionsWidget(), 84, 84, settings = actions(WidgetStyle.TONAL, WidgetShape.CIRCLE, BLUETOOTH)),
            cell(MyActionsWidget(), 84, 84, settings = actions(WidgetStyle.VIVID, WidgetShape.ARCH, NOTE)),
            cell(MyActionsWidget(), 84, 84, settings = actions(WidgetStyle.TRANSPARENT, WidgetShape.ROUNDED, WIFI)),
        ),
        listOf(cell(MyActionsWidget(), 184, 184), cell(MyActionsWidget(), 184, 184, WidgetStyle.OUTLINE)),
        listOf(cell(MyActionsWidget(), 380, 160, WidgetStyle.TONAL)),
        listOf(cell(MyActionsWidget(), 380, 160, WidgetStyle.VIVID)),
    )

    /** The widgets that listen for one tool: "שיר" and "חיוג" as bars, "הכתבה" and "חיוג" as shaped buttons. */
    @Test
    fun listen() = board(
        "widget_listen",
        listOf(cell(SongWidget(), 380, 72)),
        listOf(cell(DialWidget(), 380, 72, WidgetStyle.TONAL)),
        listOf(cell(SongWidget(), 380, 72, WidgetStyle.VIVID)),
        listOf(cell(DialWidget(), 380, 72, WidgetStyle.TRANSPARENT)),
        listOf(cell(SongWidget(), 380, 72, WidgetStyle.OUTLINE)),
        listOf(
            cell(DictateWidget(), 84, 84),
            cell(DictateWidget(), 84, 84, settings = shaped(WidgetStyle.TONAL, WidgetShape.COOKIE)),
            cell(DialWidget(), 84, 84, WidgetStyle.VIVID),
            cell(DialWidget(), 84, 84, settings = shaped(WidgetStyle.OUTLINE, WidgetShape.ARCH)),
        ),
    )

    /** "חיוג" at 4×2 with the sketch's contacts, in the five styles, and without contacts. */
    @Test
    fun dialContacts() = board(
        "widget_dial",
        listOf(cell(DialWidget(), 380, 190, settings = dial(WidgetStyle.SYSTEM))),
        listOf(cell(DialWidget(), 380, 190, settings = dial(WidgetStyle.TONAL))),
        listOf(cell(DialWidget(), 380, 190, settings = dial(WidgetStyle.VIVID))),
        listOf(cell(DialWidget(), 380, 190, settings = dial(WidgetStyle.TRANSPARENT))),
    )

    @Test
    fun dialContactsOutline() = board(
        "widget_dial_outline",
        listOf(cell(DialWidget(), 380, 190, settings = dial(WidgetStyle.OUTLINE))),
        listOf(cell(DialWidget(), 380, 170)),
    )

    /** "זמני היום" on the sketches' Wednesday at 08:30, in Jerusalem: 4×2 in the five styles, 5×2 and 2×2. */
    @Test
    fun zmanim() = board(
        "widget_zmanim",
        listOf(cell(ZmanimWidget(), 380, 190)),
        listOf(cell(ZmanimWidget(), 380, 190, WidgetStyle.TONAL)),
        listOf(cell(ZmanimWidget(), 380, 190, WidgetStyle.VIVID)),
        listOf(
            cell(ZmanimWidget(), 184, 184, WidgetStyle.TRANSPARENT),
            cell(ZmanimWidget(), 184, 184, WidgetStyle.OUTLINE),
        ),
    )

    /** After nightfall midnight is marked, and after it it is tomorrow's day, with the first zman marked. */
    @Test
    fun zmanimAtNight() {
        app.clock = WidgetShots.clockAt(LocalDateTime.of(2026, 12, 16, 20, 0))
        val night = cell(ZmanimWidget(), 380, 190)
        app.clock = WidgetShots.clockAt(LocalDateTime.of(2026, 12, 16, 23, 40))
        board("widget_zmanim_night", listOf(night), listOf(cell(ZmanimWidget(), 380, 190)))
    }

    /** With zmanim chosen in its settings: all the screen's, and three. */
    @Test
    fun zmanimChosen() {
        val all = WidgetSettings(zmanim = DayZmanim.names.keys)
        val three = WidgetSettings(zmanim = setOf("sof_shma", "sunset", "chatzot_layla"))
        board(
            "widget_zmanim_chosen",
            listOf(cell(ZmanimWidget(), 380, 230, settings = all)),
            listOf(cell(ZmanimWidget(), 184, 184, settings = three), cell(ZmanimWidget(), 184, 84, settings = three)),
        )
    }

    /** "מניינים" on the sketches' Wednesday at 12:50: today's that are still to come, one row of cells, and none saved. */
    @Test
    fun minyanim() {
        app.clock = WidgetShots.clockAt(LocalDateTime.of(2026, 12, 16, 12, 50))
        WidgetShots.minyanim(app.graph)
        board(
            "widget_minyanim",
            listOf(cell(MinyanimWidget(), 380, 190)),
            listOf(cell(MinyanimWidget(), 380, 72, WidgetStyle.TONAL)),
            listOf(cell(MinyanimWidget(), 184, 184), cell(MinyanimWidget(), 184, 84, WidgetStyle.OUTLINE)),
        )
    }

    @Test
    fun minyanimEmpty() = board(
        "widget_minyanim_empty",
        listOf(cell(MinyanimWidget(), 380, 190)),
        listOf(cell(MinyanimWidget(), 184, 84)),
    )

    /**
     * "חודש" on the sketches' Wednesday: December, with Chanuka filled and the team meeting of the phone's calendar and
     * the reminders as bars, in three styles (the others in [monthHebrew]).
     */
    @Test
    fun month() = board(
        "widget_month",
        listOf(cell(MonthWidget(), 380, 280)),
        listOf(cell(MonthWidget(), 380, 280, WidgetStyle.TONAL)),
        listOf(cell(MonthWidget(), 380, 280, WidgetStyle.VIVID)),
    )

    /** The Hebrew month, as the calendar was last left in it, in the transparent and the outline styles. */
    @Test
    fun monthHebrew() {
        WidgetShots.monthBasis(app, "HEBREW")
        board(
            "widget_month_hebrew",
            listOf(cell(MonthWidget(), 380, 280, WidgetStyle.TRANSPARENT)),
            listOf(cell(MonthWidget(), 380, 280, WidgetStyle.OUTLINE)),
        )
    }

    /** As the calendar shows it when its settings say one kind of dates: Hebrew alone, and Gregorian alone. */
    @Test
    fun monthOneKindOfDates() {
        try {
            runBlocking { app.graph.settings.editCalendar { it.copy(dates = CalendarDates.HEBREW) } }
            val hebrew = cell(MonthWidget(), 380, 280)
            board("widget_month_hebrew_dates", listOf(hebrew), listOf(cell(MonthWidget(), 280, 200)))
            runBlocking { app.graph.settings.editCalendar { it.copy(dates = CalendarDates.GREGORIAN) } }
            board("widget_month_gregorian_dates", listOf(hebrew), listOf(cell(MonthWidget(), 280, 200)))
        } finally {
            runBlocking { app.graph.settings.editCalendar { it.copy(dates = CalendarDates.BOTH) } }
        }
    }

    /** What the launcher's widget picker shows for the wide widgets, on Android 12 to 14 and before Android 12. */
    @Test
    fun pickerPreviews() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val density = activity.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF22596A.toInt())
            setPadding(px(15), px(16), px(15), px(4))
        }
        activity.setContentView(root)
        val pieces = listOf(
            WidgetR.layout.widget_month_preview to 220,
            WidgetR.layout.widget_suggestions_preview to 72,
            WidgetR.layout.widget_zmanim_preview to 150,
        )
        for ((layout, height) in pieces) {
            val row = LinearLayout.LayoutParams(px(300), px(height)).apply { bottomMargin = px(12) }
            root.addView(activity.layoutInflater.inflate(layout, root, false), row)
        }
        val image = ImageView(activity).apply { setImageResource(WidgetR.drawable.widget_preview_month_image) }
        root.addView(image, LinearLayout.LayoutParams(px(280), px(200)))
        ShotDevice.check { root.captureRoboImage(Shots.path("widget_picker_previews")) }
    }

    /** The six styles side by side, like design/screenshots/…/widget-styles.png. */
    @Test
    fun styles() = board(
        "widget_styles",
        listOf(cell(ListWidget(), 184, 200, WidgetStyle.SYSTEM), cell(ListWidget(), 184, 200, WidgetStyle.TONAL)),
        listOf(cell(ListWidget(), 184, 200, WidgetStyle.VIVID), cell(ListWidget(), 184, 200, WidgetStyle.TRANSPARENT)),
        listOf(cell(ListWidget(), 184, 200, WidgetStyle.OUTLINE), cell(ListWidget(), 184, 200, WidgetStyle.APP)),
    )

    // Every widget on the mini phone, in the sizes of the catalog (docs/design/widgets.md) on its five-column grid.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneCommandBar() = board(
        "widget_command_bar",
        listOf(miniCell(CommandBarWidget(), 4, 1)),
        // The narrowest it can be made.
        listOf(miniCell(CommandBarWidget(), 3, 1, WidgetStyle.TONAL)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneQuickCapture() = board(
        "widget_quick_capture",
        listOf(miniCell(QuickCaptureWidget(), 1, 1), miniCell(QuickCaptureWidget(), 2, 1)),
        listOf(miniCell(QuickCaptureWidget(), 2, 2), cell(QuickCaptureWidget(), 124, 170, WidgetStyle.VIVID)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneList() = board(
        "widget_list",
        listOf(miniCell(ListWidget(), 4, 2)),
        listOf(miniCell(ListWidget(), 2, 2), miniCell(ListWidget(), 2, 2, WidgetStyle.TONAL)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNote() = board(
        "widget_note",
        listOf(miniCell(NoteWidget(), 4, 2)),
        listOf(miniCell(NoteWidget(), 2, 2), miniCell(NoteWidget(), 2, 1)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotes() = board(
        "widget_notes",
        listOf(miniCell(NotesWidget(), 4, 2)),
        listOf(miniCell(NotesWidget(), 4, 3)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNextUp() = board(
        "widget_next_up",
        listOf(miniCell(NextUpWidget(), 4, 2)),
        listOf(miniCell(NextUpWidget(), 4, 1)),
        listOf(miniCell(NextUpWidget(), 2, 1), miniCell(NextUpWidget(), 2, 1, WidgetStyle.OUTLINE)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneHebrewDate() = board(
        "widget_hebrew_date",
        listOf(miniCell(HebrewDateWidget(), 4, 1)),
        listOf(miniCell(HebrewDateWidget(), 2, 1), miniCell(HebrewDateWidget(), 2, 1, WidgetStyle.TONAL)),
        listOf(miniCell(HebrewDateWidget(), 2, 2), cell(HebrewDateWidget(), 124, 124, WidgetStyle.VIVID)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSuggestions() = board(
        "widget_suggestions",
        listOf(miniCell(SuggestionsWidget(), 4, 1)),
        listOf(miniCell(SuggestionsWidget(), 4, 2)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneMyActions() = board(
        "widget_my_actions",
        listOf(miniCell(MyActionsWidget(), 1, 1), miniCell(MyActionsWidget(), 2, 2)),
        listOf(miniCell(MyActionsWidget(), 4, 2)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneListen() = board(
        "widget_listen",
        listOf(miniCell(SongWidget(), 4, 1)),
        listOf(miniCell(DialWidget(), 4, 1, WidgetStyle.TONAL)),
        listOf(miniCell(DictateWidget(), 1, 1), miniCell(DialWidget(), 1, 1)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneZmanim() = board(
        "widget_zmanim",
        listOf(miniCell(ZmanimWidget(), 4, 2)),
        listOf(miniCell(ZmanimWidget(), 2, 2), miniCell(ZmanimWidget(), 2, 2, WidgetStyle.TONAL)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneMinyanim() {
        app.clock = WidgetShots.clockAt(LocalDateTime.of(2026, 12, 16, 12, 50))
        WidgetShots.minyanim(app.graph)
        board(
            "widget_minyanim",
            listOf(miniCell(MinyanimWidget(), 4, 2)),
            listOf(miniCell(MinyanimWidget(), 2, 2), miniCell(MinyanimWidget(), 2, 1)),
        )
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneMonth() = board(
        "widget_month",
        listOf(miniCell(MonthWidget(), 4, 3)),
        // As low as it can be made.
        listOf(cell(MonthWidget(), 250, 180)),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneDial() = board(
        "widget_dial",
        listOf(cell(DialWidget(), 4 * 68 - 11, 2 * 102 - 13, settings = dial(WidgetStyle.SYSTEM))),
        listOf(cell(DialWidget(), 4 * 68 - 11, 2 * 102 - 13, settings = dial(WidgetStyle.TONAL))),
    )
}

/** The contacts of the sketch `widgets-act`, made up. */
private val SKETCH_CONTACTS = listOf("אמא", "דנה", "נועה", "סבא", "רוני").mapIndexed { index, name ->
    WidgetContact(name, "05000000${index}0")
}

private fun dial(style: WidgetStyle) = WidgetSettings(style = style, contacts = SKETCH_CONTACTS)

private fun shaped(style: WidgetStyle, shape: WidgetShape) = WidgetSettings(style = style, shape = shape)

private val BLUETOOTH = listOf(ActionCatalog.BLUETOOTH)
private val NOTE = listOf(ActionCatalog.NOTE)
private val WIFI = listOf(ActionCatalog.WIFI)

private fun actions(style: WidgetStyle, shape: WidgetShape, ids: List<String>) =
    WidgetSettings(style = style, shape = shape, actionIds = ids)

/** One widget on the board: [widget] at [width]×[height] dp with [settings]. */
internal class WidgetCell(val widget: GlanceAppWidget, val size: DpSize, val settings: WidgetSettings)

private fun capture(style: WidgetStyle, shape: WidgetShape, action: CaptureAction) =
    WidgetSettings(style = style, shape = shape, captureAction = action)

internal fun cell(
    widget: GlanceAppWidget,
    width: Int,
    height: Int,
    style: WidgetStyle = WidgetStyle.SYSTEM,
    settings: WidgetSettings = WidgetSettings(style = style),
) = WidgetCell(widget, DpSize(width.dp, height.dp), settings)

/**
 * A widget of [columns]×[rows] cells on the mini phone's home screen: with five columns in 349dp, four cells are 261dp
 * wide and one row is 89dp high, as in the sketches (`design/screenshots/small-phone/widgets-1.png`).
 */
private fun miniCell(widget: GlanceAppWidget, columns: Int, rows: Int, style: WidgetStyle = WidgetStyle.SYSTEM) =
    cell(widget, width = columns * 68 - 11, height = rows * 102 - 13, style)

/**
 * Lays the [rows] of widgets out on a home-screen-like gradient (RTL, as the phone qualifiers say) and captures
 * them as [name].
 */
internal fun board(name: String, vararg rows: List<WidgetCell>) {
    val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    if (Shots.onMiniPhone) activity.resources.displayMetrics.scaleTextInStraightLine()
    val density = activity.resources.displayMetrics.density
    fun px(dp: Float) = (dp * density).toInt()
    val root = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF3E8290.toInt(), 0xFF22596A.toInt(), 0xFF103845.toInt()),
        )
        setPadding(px(15f), px(16f), px(15f), px(4f))
    }
    activity.setContentView(
        root,
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
    )
    for (row in rows) {
        val line = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        row.forEachIndexed { index, cell ->
            val views = runBlocking {
                cell.widget.compose(activity, size = cell.size, state = cell.settings.toPreferences())
            }
            // Collections (lazy lists) apply only inside an AppWidgetHostView, as on a launcher.
            val frame = AppWidgetHostView(activity)
            frame.addView(views.apply(activity, frame))
            line.addView(
                frame,
                LinearLayout.LayoutParams(px(cell.size.width.value), px(cell.size.height.value)).apply {
                    if (index > 0) marginStart = px(12f)
                },
            )
        }
        root.addView(
            line,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(12f)
            },
        )
    }
    ShotDevice.check { root.captureRoboImage(Shots.path(name)) }
    ShotDevice.check {
        assertNothingCut(name, root.texts().filter { it.text.isNotEmpty() && it.isCut() }.map { it.text.toString() })
    }
}

/**
 * Text in a widget grows with the system font in a straight line until Android 13, and from Android 14 on along a curve
 * that spares large text. The mini phone's widgets are drawn with the straight line: it is what that phone does, and it
 * takes more room.
 */
private fun DisplayMetrics.scaleTextInStraightLine() {
    DisplayMetrics::class.java.getField("fontScaleConverter").set(this, null)
}

private fun View.texts(): List<TextView> = when (this) {
    is TextView -> listOf(this)
    is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
    else -> emptyList()
}

/** Whether the view ends its text with "…", or has less room than the text takes. */
private fun TextView.isCut(): Boolean {
    val layout = layout ?: return false
    val lines = 0 until layout.lineCount
    return lines.any { layout.getEllipsisCount(it) > 0 } ||
        layout.height > height - compoundPaddingTop - compoundPaddingBottom ||
        lines.any { layout.getLineMax(it) > width - compoundPaddingLeft - compoundPaddingRight }
}

/** The shared configuration screen (docs/design/widgets.md, "הגדרת ווידג'ט") over a wallpaper-like background. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = WidgetShotsApp::class)
class WidgetConfigScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val app: WidgetShotsApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun transparentList() {
        WidgetShots.seed(app.graph)
        val lists = runBlocking { app.graph.lists.summaries.first() }
        configShot(
            name = "widget_config",
            kind = WidgetKind.LIST,
            settings = WidgetSettings(style = WidgetStyle.TRANSPARENT, opacity = 72),
            size = DpSize(300.dp, 210.dp),
            choices = ContentChoices(lists = lists),
        )
    }

    /** A widget with a shaped 2×2 layout: the shape section, here with the vivid style. */
    @Test
    fun hebrewDateShape() = configShot(
        name = "widget_config_shape",
        kind = WidgetKind.HEBREW_DATE,
        settings = WidgetSettings(style = WidgetStyle.VIVID, shape = WidgetShape.CIRCLE),
        size = DpSize(170.dp, 170.dp),
        choices = ContentChoices(),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneTransparentList() = transparentList()

    /** "חיוג": the chosen contacts, each with a way to remove it, and the picker for one more. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneDialContacts() = configShot(
        name = "widget_config_dial",
        kind = WidgetKind.DIAL,
        settings = WidgetSettings(contacts = SKETCH_CONTACTS.take(3)),
        size = DpSize(300.dp, 190.dp),
        choices = ContentChoices(),
    )

    /** "הפעולות שלי": a check for each action, in the order chosen, and the 1×1 shape. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneMyActions() = configShot(
        name = "widget_config_actions",
        kind = WidgetKind.MY_ACTIONS,
        settings = WidgetSettings(actionIds = listOf("torch", "bluetooth", "note", "shabbat")),
        size = DpSize(170.dp, 170.dp),
        choices = ContentChoices(actions = ActionCatalog.all),
    )

    /** "זמני היום": a check for each of the zmanim screen's times. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneZmanim() = configShot(
        name = "widget_config_zmanim",
        kind = WidgetKind.ZMANIM,
        settings = WidgetSettings(),
        size = DpSize(300.dp, 190.dp),
        choices = ContentChoices(zmanim = DayZmanim.names),
    )

    private fun configShot(
        name: String,
        kind: WidgetKind,
        settings: WidgetSettings,
        size: DpSize,
        choices: ContentChoices,
    ) {
        val views = runBlocking { kind.widget().compose(app, size = size, state = settings.toPreferences()) }
        compose.capture(name, preset = StylePresets.Dynamic) {
            Box(
                Modifier.background(
                    Brush.verticalGradient(listOf(Color(0xFF3E8290), Color(0xFF22596A), Color(0xFF103845))),
                ),
            ) {
                WidgetConfigScreen(
                    kind = kind,
                    settings = settings,
                    choices = choices,
                    opacityFloor = 64,
                    onChange = {},
                    onSave = {},
                    onCancel = {},
                ) {
                    AndroidView(
                        factory = { context ->
                            AppWidgetHostView(context).apply { addView(views.apply(context, this)) }
                        },
                        modifier = Modifier.requiredSize(size),
                    )
                }
            }
        }
    }
}
