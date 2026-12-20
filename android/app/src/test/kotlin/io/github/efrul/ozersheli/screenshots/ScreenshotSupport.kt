package io.github.efrul.ozersheli.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.data.suggest.SuggestionCatalog
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import io.github.efrul.ozersheli.data.suggest.SuggestionSignals
import io.github.efrul.ozersheli.data.suggest.UpcomingReminder
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.nlu.ActionLabels
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Shared setup for the Roborazzi screenshot tests. Reference images are committed under src/test/screenshots/
 * (the Roborazzi outputDir in build.gradle.kts); record them with `./gradlew :android:app:recordRoborazziDebug` and
 * check them with `verifyRoborazziDebug`.
 *
 * Every screen gets fixed data and a fixed clock, and wallpaper colors are off, so the images depend only on the code.
 */
internal object Shots {
    /** Hebrew, right to left, the phone of docs/dev/testing.md §3 (411×891dp) at xhdpi to keep the PNGs small. */
    const val PHONE = "he-rIL-ldrtl-w411dp-h891dp-xhdpi"

    /** The small phone of docs/dev/testing.md §3. */
    const val SMALL_PHONE = "he-rIL-ldrtl-w360dp-h640dp-xhdpi"

    const val SDK = 36

    private const val DIR = "src/test/screenshots"

    fun path(name: String) = "$DIR/$name.png"
}

/**
 * Sets [content] inside [OzerTheme] without wallpaper colors (the dynamic preset uses its fixed seed). [fontScale]
 * stands in for the system font size setting.
 */
internal fun ComposeContentTestRule.setThemed(
    preset: StylePreset = StylePresets.Expressive,
    dark: Boolean = false,
    shapes: ShapeFamily = preset.shapes,
    fontScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            OzerTheme(preset = preset, shapeFamily = shapes, darkTheme = dark, dynamicColor = false) { content() }
        }
    }
}

/** Sets [content] as [setThemed] does and captures the whole window as [name]. */
internal fun ComposeContentTestRule.capture(
    name: String,
    preset: StylePreset = StylePresets.Expressive,
    dark: Boolean = false,
    shapes: ShapeFamily = preset.shapes,
    fontScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    setThemed(preset, dark, shapes, fontScale, content)
    onRoot().captureRoboImage(Shots.path(name))
}

/**
 * Captures every window as [name]: a dialog together with the screen under it. A dialog is a window of its own, so
 * [capture], which takes the one Compose root, cannot.
 */
@OptIn(ExperimentalRoborazziApi::class)
internal fun captureScreen(name: String) = captureScreenRoboImage(Shots.path(name))

/** The data the screens show: one morning in December, in Israel. */
internal object SampleData {
    val zone: ZoneId = ZoneId.of("Asia/Jerusalem")

    /** Wednesday, 16 December 2026, 08:30. */
    val now: LocalDateTime = LocalDateTime.of(2026, 12, 16, 8, 30)

    private fun millis(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    private val created = millis(now.minusDays(3))

    private val tomorrowAt8 = now.plusDays(1).withHour(8).withMinute(0)

    val reminders = listOf(
        Reminder(
            id = 1,
            text = "לקחת את הכביסה מהמייבש",
            triggerAt = millis(now.withHour(9).withMinute(0)),
            createdAt = created,
        ),
        Reminder(
            id = 2,
            text = "להתקשר לסבתא",
            triggerAt = millis(now.withHour(17).withMinute(30)),
            repeat = ReminderRepeat.WEEKLY,
            createdAt = created,
        ),
        Reminder(id = 3, text = "לשלם את חשבון החשמל", triggerAt = millis(tomorrowAt8), createdAt = created),
    )

    val lists = listOf(
        ListSummary(id = 1, name = "קניות", icon = "cart", pinned = true, total = 8, doneCount = 3),
        ListSummary(id = 2, name = "משימות לבית", icon = "home", pinned = false, total = 5, doneCount = 1),
        ListSummary(id = 3, name = "מתנות לחנוכה", icon = null, pinned = false, total = 4, doneCount = 4),
    )

    /** The open items of [lists], for the cards' items line (the same as [shopping] for "קניות"). */
    val listItems = mapOf(
        1L to listOf("חלב", "לחם מחמצת", "עגבניות", "גבינה צהובה", "קפה"),
        2L to listOf("להחליף נורה במטבח", "לתקן את הברז", "לסדר את המחסן", "לנקות חלונות"),
    )

    val notes = listOf(
        Note(
            id = 1,
            title = "קוד לשער",
            body = "4512, ואחר כך המפתח הקטן",
            color = "yellow",
            pinned = true,
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 2,
            title = "רעיונות לסוף השבוע",
            body = "טיול בנחל עמוד, פיקניק בפארק הירקון, לבקר את דודה רינה",
            color = "teal",
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 3,
            title = "",
            body = "מידת נעליים של נועה: 31",
            color = "pink",
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 4,
            title = "מתכון לעוגיות",
            body = "2 כוסות קמח, כוס סוכר, 200 גרם חמאה, 2 ביצים, שוקולד צ׳יפס",
            color = null,
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 5,
            title = "חניה",
            body = "קומה 2, ליד המעלית",
            color = "blue",
            createdAt = created,
            updatedAt = created,
        ),
    )

    /** Requests of the last weeks, as the history table keeps them, for the suggested actions. */
    val history: List<HistoryEntry> = buildList {
        var id = 1L
        fun add(text: String, tool: String, daysAgo: Long, hour: Int, minute: Int = 0) {
            val at = millis(now.minusDays(daysAgo).withHour(hour).withMinute(minute))
            add(HistoryEntry(id = id++, text = text, source = "voice", outcome = "done", toolId = tool, createdAt = at))
        }
        listOf(1L, 2L, 7L).forEach { add("טיימר לעשר דקות", "timer.set", it, 8, 20) }
        listOf(1L, 2L, 3L, 5L).forEach { add("נווט הביתה", "navigate.home", it, 17, 30) }
        listOf(1L, 3L, 4L).forEach { add("תתקשר לאמא", "phone.call", it, 18) }
        listOf(2L, 6L).forEach { add("להדליק את הפנס", "torch.set", it, 22) }
    }

    /** Neutral names for the learned actions, from the repository's lexicon, as the app names them. */
    private val actionLabels: ActionLabels by lazy {
        val dir = generateSequence(java.io.File("").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "nlu-data/he") }
            .first { it.isDirectory }
        ActionLabels(LexiconYaml.loadDir(dir.toPath()))
    }

    /** The ranked suggestions for [now]: a pinned note, the morning, habits, and the 09:00 reminder coming up. */
    val suggestions: List<RankedSuggestion> = SuggestionRanker(labeler = { actionLabels.of(it) }).rank(
        now = now.atZone(zone).toInstant(),
        zone = zone,
        history = history,
        pinned = listOf(SuggestionCatalog.NOTE),
        signals = SuggestionSignals(
            nextReminder = UpcomingReminder(
                text = "לקחת את הכביסה מהמייבש",
                at = now.withHour(9).withMinute(0).atZone(zone).toInstant(),
            ),
        ),
    )

    val shopping = TaskListWithItems(
        list = TaskList(id = 1, name = "קניות", icon = "cart", pinned = true, createdAt = created),
        // Quantities as in the sketch (the design review, D39).
        items = listOf(
            Triple("חלב", false, "×2"),
            Triple("לחם מחמצת", false, null),
            Triple("עגבניות", false, "1 ק״ג"),
            Triple("גבינה צהובה", false, null),
            Triple("קפה", false, null),
            Triple("ביצים", true, "12"),
            Triple("תפוחים", true, null),
            Triple("שמן זית", true, null),
        ).mapIndexed { index, (text, done, quantity) ->
            ListItem(
                id = index + 1L,
                listId = 1,
                text = text,
                done = done,
                position = index,
                createdAt = created,
                quantity = quantity,
            )
        },
    )
}
