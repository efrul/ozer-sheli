package io.github.efrul.ozersheli.screenshots

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.LinearLayout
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
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.widgets.WidgetDependencies
import io.github.efrul.ozersheli.widgets.WidgetDependenciesProvider
import io.github.efrul.ozersheli.widgets.commandbar.CommandBarWidget
import io.github.efrul.ozersheli.widgets.config.ContentChoices
import io.github.efrul.ozersheli.widgets.config.WidgetConfigScreen
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetStyle
import io.github.efrul.ozersheli.widgets.list.ListWidget
import kotlinx.coroutines.flow.first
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
import java.time.ZoneId
import java.time.ZonedDateTime

/** An application whose widgets read an in-memory database with fixed data and a fixed clock. */
class WidgetShotsApp :
    Application(),
    WidgetDependenciesProvider {
    val graph: AppGraph by lazy { AppGraph(this, WidgetShots.clock, OzerDatabase::inMemory) }

    override val widgetDependencies: WidgetDependencies get() = graph
}

internal object WidgetShots {
    val zone: ZoneId = ZoneId.of("Asia/Jerusalem")

    /** Wednesday 16 December 2026, 08:30, as in the sketches. */
    val clock: Clock = Clock.fixed(ZonedDateTime.of(2026, 12, 16, 8, 30, 0, 0, zone).toInstant(), zone)

    /** The data of the sketches: a pinned shopping list with one item in the cart. */
    fun seed(graph: AppGraph) = runBlocking {
        val lists = graph.lists
        val shopping = lists.createList("קניות", icon = "cart")
        val items = lists.addItems(shopping.id, listOf("חלב 3%", "לחם אחיד פרוס", "עגבניות", "ביצים L", "גבינה לבנה"))
        lists.setDone(items[3].id, true)
        lists.setPinned(shopping.id, true)
        lists.createList("מטלות")
        Unit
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

    /** The six styles side by side, like design/screenshots/…/widget-styles.png. */
    @Test
    fun styles() = board(
        "widget_styles",
        listOf(cell(ListWidget(), 184, 200, WidgetStyle.SYSTEM), cell(ListWidget(), 184, 200, WidgetStyle.TONAL)),
        listOf(cell(ListWidget(), 184, 200, WidgetStyle.VIVID), cell(ListWidget(), 184, 200, WidgetStyle.TRANSPARENT)),
        listOf(cell(ListWidget(), 184, 200, WidgetStyle.OUTLINE), cell(ListWidget(), 184, 200, WidgetStyle.APP)),
    )
}

/** One widget on the board: [widget] at [width]×[height] dp with [settings]. */
internal class WidgetCell(val widget: GlanceAppWidget, val size: DpSize, val settings: WidgetSettings)

internal fun cell(
    widget: GlanceAppWidget,
    width: Int,
    height: Int,
    style: WidgetStyle = WidgetStyle.SYSTEM,
    settings: WidgetSettings = WidgetSettings(style = style),
) = WidgetCell(widget, DpSize(width.dp, height.dp), settings)

/**
 * Lays the [rows] of widgets out on a home-screen-like gradient (RTL, as the phone qualifiers say) and captures
 * them as [name].
 */
internal fun board(name: String, vararg rows: List<WidgetCell>) {
    val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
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
    root.captureRoboImage(Shots.path(name))
}

/** The shared configuration screen (docs/design/widgets.md, "הגדרת ווידג'ט") over a wallpaper-like background. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = WidgetShotsApp::class)
class WidgetConfigScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: WidgetShotsApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun transparentList() {
        WidgetShots.seed(app.graph)
        val settings = WidgetSettings(style = WidgetStyle.TRANSPARENT, opacity = 72)
        val size = DpSize(300.dp, 210.dp)
        val views = runBlocking { ListWidget().compose(app, size = size, state = settings.toPreferences()) }
        val lists = runBlocking { app.graph.lists.summaries.first() }
        compose.capture("widget_config", preset = StylePresets.Dynamic) {
            Box(
                Modifier.background(
                    Brush.verticalGradient(listOf(Color(0xFF3E8290), Color(0xFF22596A), Color(0xFF103845))),
                ),
            ) {
                WidgetConfigScreen(
                    kind = WidgetKind.LIST,
                    settings = settings,
                    choices = ContentChoices(lists = lists),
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
